package dev.shizukuhub.adb

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withContext
import moe.shizuku.manager.adb.AdbException
import moe.shizuku.manager.adb.AdbKey
import moe.shizuku.manager.adb.AdbMessage
import moe.shizuku.manager.adb.AdbProtocol
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

private const val TAG = "AdbConnection"

/**
 * 支持多路流复用的 ADB 会话（Apache-2.0，无 GPL 依赖）。
 * - openStream(destination): shell:/exec:/sync: 等通用流
 * - execCommand(cmd): 一次性执行并返回 UTF-8 输出
 * - pushBytes / pushStream: 通过 ADB sync: SEND 协议推送文件（如 remote_agent.dex、APK）
 * - openShellSession(): 持久交互式 Shell 会话，支持 Ctrl+C 与实时 Flow 输出
 */
class AdbConnection(
    private val transport: AdbTransport,
    private val key: AdbKey,
    private val hostForTls: String = "127.0.0.1",
    private val portForTls: Int = 5555
) : Closeable {

    private val nextLocalId = AtomicInteger(1)
    private val streams = ConcurrentHashMap<Int, AdbStream>()
    private val closed = AtomicBoolean(false)
    private var readerThread: Thread? = null

    @Volatile
    var peerBanner: String = ""
        private set

    @Volatile
    var maxDataPayload: Int = AdbProtocol.A_MAXDATA
        private set

    val isConnected: Boolean
        get() = !closed.get() && transport.isOpen

    fun connect(timeoutMs: Long = 15_000, requireTls: Boolean = false) {
        val handshakeTimeoutMs = timeoutMs.coerceIn(1_000L, 60_000L).toInt()
        try {
            transport.open()
            transport.setReadTimeout(handshakeTimeoutMs)
            transport.writeMessage(
                AdbMessage(AdbProtocol.A_CNXN, AdbProtocol.A_VERSION, AdbProtocol.A_MAXDATA, "host::")
            )

            var msg = transport.readMessage()
            if (requireTls && msg.command != AdbProtocol.A_STLS) throw AdbException("请使用无线调试的 TLS 连接端口")
            if (msg.command == AdbProtocol.A_STLS) {
                if (!transport.supportsTlsUpgrade) {
                    throw AdbException("Peer requested A_STLS but transport ${transport.label} does not support TLS")
                }
                transport.writeMessage(AdbMessage(AdbProtocol.A_STLS, AdbProtocol.A_STLS_VERSION, 0, null as ByteArray?))
                transport.upgradeToTls(key, hostForTls, portForTls)
                msg = transport.readMessage()
            } else if (msg.command == AdbProtocol.A_AUTH) {
                if (msg.arg0 != AdbProtocol.ADB_AUTH_TOKEN) {
                    throw AdbException("Expected ADB_AUTH_TOKEN, got ${msg.arg0}")
                }
                transport.writeMessage(
                    AdbMessage(AdbProtocol.A_AUTH, AdbProtocol.ADB_AUTH_SIGNATURE, 0, key.sign(msg.data))
                )
                msg = transport.readMessage()
                if (msg.command != AdbProtocol.A_CNXN) {
                    transport.writeMessage(
                        AdbMessage(AdbProtocol.A_AUTH, AdbProtocol.ADB_AUTH_RSAPUBLICKEY, 0, key.adbPublicKey)
                    )
                    msg = transport.readMessage()
                }
            }

            if (msg.command != AdbProtocol.A_CNXN) {
                throw AdbException("ADB handshake failed: ${msg.toStringShort()}")
            }
            maxDataPayload = msg.arg1.coerceIn(4096, AdbProtocol.A_MAXDATA)
            peerBanner = msg.data?.toString(Charsets.UTF_8)?.trimEnd('\u0000').orEmpty()
            // 握手成功后恢复读超时为 0，避免交互式 Shell 空闲时被误断开
            transport.setReadTimeout(0)

            readerThread = Thread({ readLoop() }, "AdbReader-${transport.label}").apply {
                isDaemon = true
                start()
            }
        } catch (t: Throwable) {
            closed.set(true)
            runCatching { transport.close() }
            throw t
        }
    }

    private fun readLoop() {
        try {
            while (!closed.get()) {
                val msg = transport.readMessage()
                when (msg.command) {
                    AdbProtocol.A_OKAY -> {
                        val stream = streams[msg.arg1]
                        if (stream != null) {
                            stream.onOkay(msg.arg0)
                        } else if (msg.arg0 != 0) {
                            // 迟到 A_OKAY（如 openStream 超时已移除），立即回发 A_CLSE 避免远端流泄漏
                            runCatching {
                                sendMessage(AdbMessage(AdbProtocol.A_CLSE, msg.arg1, msg.arg0, null as ByteArray?))
                            }
                        }
                    }
                    AdbProtocol.A_WRTE -> {
                        val stream = streams[msg.arg1]
                        if (stream != null) {
                            stream.onData(msg.data ?: ByteArray(0))
                            sendMessage(AdbMessage(AdbProtocol.A_OKAY, msg.arg1, msg.arg0, null as ByteArray?))
                        } else {
                            sendMessage(AdbMessage(AdbProtocol.A_CLSE, msg.arg1, msg.arg0, null as ByteArray?))
                        }
                    }
                    AdbProtocol.A_CLSE -> {
                        val stream = streams.remove(msg.arg1)
                        if (stream != null) {
                            sendMessage(AdbMessage(AdbProtocol.A_CLSE, msg.arg1, msg.arg0, null as ByteArray?))
                            stream.onRemoteClosed()
                        }
                    }
                    else -> Log.d(TAG, "Ignored ADB command: ${msg.toStringShort()}")
                }
            }
        } catch (e: Throwable) {
            if (!closed.get()) {
                Log.w(TAG, "ADB read loop ended (${transport.label}): ${e.message}")
            }
        } finally {
            closeAllStreams()
        }
    }

    internal fun sendMessage(message: AdbMessage) {
        if (closed.get()) throw AdbException("AdbConnection is closed")
        transport.writeMessage(message)
    }

    fun openStream(destination: String, timeoutMs: Long = 10_000): AdbStream {
        check(!closed.get()) { "AdbConnection is closed" }
        val localId = nextLocalId.getAndIncrement()
        val stream = AdbStream(this, localId, maxDataPayload)
        streams[localId] = stream
        sendMessage(AdbMessage(AdbProtocol.A_OPEN, localId, 0, destination))
        if (!stream.awaitOpen(timeoutMs)) {
            streams.remove(localId)
            throw AdbException("Timed out opening ADB stream: $destination")
        }
        if (stream.isClosed) {
            streams.remove(localId)
            throw AdbException("Remote rejected ADB stream: $destination")
        }
        return stream
    }

    fun execCommand(command: String, timeoutMs: Long = 30_000): String {
        val maxBytes = 2 * 1024 * 1024
        val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs.coerceAtLeast(1L))
        val out = ByteArrayOutputStream()
        var truncated = false
        openStream("shell:$command", timeoutMs).use { stream ->
            while (true) {
                val remainingMs = TimeUnit.NANOSECONDS.toMillis(deadline - System.nanoTime())
                if (remainingMs <= 0L) throw AdbException("命令执行超时")
                val chunk = stream.readChunkBlockingOrTimeout(remainingMs) ?: break
                if (truncated) continue
                val remain = maxBytes - out.size()
                if (chunk.size <= remain) {
                    out.write(chunk)
                } else {
                    if (remain > 0) out.write(chunk, 0, remain)
                    truncated = true
                }
            }
        }
        val text = out.toString(Charsets.UTF_8.name())
        return if (truncated) "$text\n[输出超过上限，已截断]" else text
    }

    fun openShellSession(): AdbShellSession {
        val stream = openStream("shell:")
        return AdbShellSession(stream)
    }

    fun pushFile(
        remotePath: String,
        input: InputStream,
        mode: Int = 0b110_100_100, // 0644
        mtimeSeconds: Int = (System.currentTimeMillis() / 1000L).toInt()
    ) {
        openStream("sync:").use { stream ->
            val pathSpec = "$remotePath,$mode".toByteArray(Charsets.UTF_8)
            val sendHdr = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(AdbProtocol.ID_SEND)
                .putInt(pathSpec.size)
                .array()
            stream.write(sendHdr)
            stream.write(pathSpec)

            val buf = ByteArray(AdbProtocol.SYNC_DATA_MAX)
            while (true) {
                val read = input.read(buf)
                if (read <= 0) break
                val dataHdr = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN)
                    .putInt(AdbProtocol.ID_DATA)
                    .putInt(read)
                    .array()
                stream.write(dataHdr)
                stream.write(buf, 0, read)
            }

            val doneHdr = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(AdbProtocol.ID_DONE)
                .putInt(mtimeSeconds)
                .array()
            stream.write(doneHdr)

            val reply = stream.readExact(8)
            val replyBuf = ByteBuffer.wrap(reply).order(ByteOrder.LITTLE_ENDIAN)
            val statusId = replyBuf.int
            val len = replyBuf.int
            if (statusId == AdbProtocol.ID_FAIL) {
                val reason = if (len > 0) stream.readExact(len).toString(Charsets.UTF_8) else "unknown"
                throw AdbException("sync SEND failed for $remotePath: $reason")
            }
            if (statusId != AdbProtocol.ID_OKAY) {
                throw AdbException("Unexpected sync status: 0x${statusId.toString(16)}")
            }
            val quitHdr = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(AdbProtocol.ID_QUIT)
                .putInt(0)
                .array()
            runCatching { stream.write(quitHdr) }
        }
    }

    internal fun onStreamClosedLocally(localId: Int, remoteId: Int) {
        streams.remove(localId)
        if (!closed.get() && remoteId != 0) {
            runCatching { sendMessage(AdbMessage(AdbProtocol.A_CLSE, localId, remoteId, null as ByteArray?)) }
        }
    }

    private fun closeAllStreams() {
        val all = streams.values.toList()
        streams.clear()
        all.forEach { it.onRemoteClosed() }
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        closeAllStreams()
        transport.close()
        readerThread?.interrupt()
    }
}

class AdbStream internal constructor(
    private val connection: AdbConnection,
    val localId: Int,
    private val maxPayload: Int
) : Closeable {

    @Volatile
    private var remoteId: Int = 0
    private val openLatch = CountDownLatch(1)
    private val writeReadyLatch = AtomicBoolean(true)
    private val writeLock = Object()
    private val closed = AtomicBoolean(false)

    private val incomingQueue = LinkedBlockingQueue<ByteArray>()
    private val eofSentinel = ByteArray(0)
    private var pendingBuffer: ByteArray = ByteArray(0)
    private var pendingOffset: Int = 0

    val isClosed: Boolean get() = closed.get()

    val incomingFlow: Flow<ByteArray> = flow {
        while (true) {
            val chunk = readChunk() ?: break
            emit(chunk)
        }
    }

    internal fun onOkay(peerId: Int) {
        if (remoteId == 0) {
            remoteId = peerId
            openLatch.countDown()
        }
        synchronized(writeLock) {
            writeReadyLatch.set(true)
            writeLock.notifyAll()
        }
    }

    internal fun onData(bytes: ByteArray) {
        if (bytes.isNotEmpty() && !closed.get()) {
            incomingQueue.offer(bytes)
        }
    }

    internal fun onRemoteClosed() {
        closed.set(true)
        openLatch.countDown()
        incomingQueue.offer(eofSentinel)
        synchronized(writeLock) {
            writeReadyLatch.set(true)
            writeLock.notifyAll()
        }
    }

    internal fun awaitOpen(timeoutMs: Long): Boolean = openLatch.await(timeoutMs, TimeUnit.MILLISECONDS)

    fun write(data: ByteArray, offset: Int = 0, length: Int = data.size - offset) {
        var pos = offset
        val end = offset + length
        while (pos < end) {
            if (closed.get()) throw AdbException("ADB stream closed")
            val chunkLen = minOf(maxPayload, end - pos)
            val chunk = data.copyOfRange(pos, pos + chunkLen)
            synchronized(writeLock) {
                while (!writeReadyLatch.get() && !closed.get()) {
                    writeLock.wait(5_000)
                    if (!writeReadyLatch.get() && !closed.get()) throw AdbException("等待写入确认超时")
                }
                if (closed.get()) throw AdbException("ADB stream closed")
                writeReadyLatch.set(false)
            }
            try {
                connection.sendMessage(AdbMessage(AdbProtocol.A_WRTE, localId, remoteId, chunk))
            } catch (t: Throwable) {
                synchronized(writeLock) {
                    writeReadyLatch.set(true)
                    writeLock.notifyAll()
                }
                throw t
            }
            pos += chunkLen
        }
    }

    fun writeString(text: String) {
        write(text.toByteArray(Charsets.UTF_8))
    }

    suspend fun readChunk(): ByteArray? = withContext(Dispatchers.IO) {
        val item = kotlinx.coroutines.runInterruptible { incomingQueue.take() }
        if (item === eofSentinel) {
            incomingQueue.offer(eofSentinel)
            null
        } else {
            item
        }
    }

    fun readChunkBlocking(timeoutMs: Long = 30_000): ByteArray? {
        val item = incomingQueue.poll(timeoutMs.coerceAtLeast(0L), TimeUnit.MILLISECONDS) ?: return null
        return if (item === eofSentinel) {
            incomingQueue.offer(eofSentinel)
            null
        } else {
            item
        }
    }

    internal fun readChunkBlockingOrTimeout(timeoutMs: Long): ByteArray? {
        val item = incomingQueue.poll(timeoutMs.coerceAtLeast(0L), TimeUnit.MILLISECONDS)
            ?: throw AdbException("命令执行超时")
        return if (item === eofSentinel) {
            incomingQueue.offer(eofSentinel)
            null
        } else {
            item
        }
    }

    fun readExact(length: Int, timeoutMs: Long = 15_000): ByteArray {
        val out = ByteArray(length)
        var filled = 0
        while (filled < length) {
            if (pendingOffset >= pendingBuffer.size) {
                val next = readChunkBlocking(timeoutMs)
                    ?: throw AdbException("Unexpected EOF reading $length bytes (got $filled)")
                pendingBuffer = next
                pendingOffset = 0
            }
            val take = minOf(length - filled, pendingBuffer.size - pendingOffset)
            System.arraycopy(pendingBuffer, pendingOffset, out, filled, take)
            pendingOffset += take
            filled += take
        }
        return out
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        incomingQueue.offer(eofSentinel)
        connection.onStreamClosedLocally(localId, remoteId)
        synchronized(writeLock) {
            writeReadyLatch.set(true)
            writeLock.notifyAll()
        }
    }
}

/**
 * 持久交互式 Shell 会话（支持保留 cd/环境变量上下文、实时流式输出与 Ctrl+C 中断）。
 */
class AdbShellSession(private val stream: AdbStream) : Closeable {
    val isAlive: Boolean get() = !stream.isClosed

    suspend fun readOutput(): String? = stream.readChunk()?.toString(Charsets.UTF_8)

    val outputChunks: Flow<ByteArray> get() = stream.incomingFlow

    fun sendCommand(command: String) {
        val line = if (command.endsWith('\n')) command else "$command\n"
        stream.writeString(line)
    }

    fun sendCtrlC() {
        stream.write(byteArrayOf(0x03))
    }

    fun sendRaw(bytes: ByteArray) {
        stream.write(bytes)
    }

    override fun close() {
        stream.close()
    }
}
