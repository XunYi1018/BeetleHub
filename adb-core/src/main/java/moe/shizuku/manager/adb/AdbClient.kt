package moe.shizuku.manager.adb

import android.os.Build
import android.util.Log
import moe.shizuku.manager.adb.AdbProtocol.ADB_AUTH_RSAPUBLICKEY
import moe.shizuku.manager.adb.AdbProtocol.ADB_AUTH_SIGNATURE
import moe.shizuku.manager.adb.AdbProtocol.ADB_AUTH_TOKEN
import moe.shizuku.manager.adb.AdbProtocol.A_AUTH
import moe.shizuku.manager.adb.AdbProtocol.A_CLSE
import moe.shizuku.manager.adb.AdbProtocol.A_CNXN
import moe.shizuku.manager.adb.AdbProtocol.A_MAXDATA
import moe.shizuku.manager.adb.AdbProtocol.A_OKAY
import moe.shizuku.manager.adb.AdbProtocol.A_OPEN
import moe.shizuku.manager.adb.AdbProtocol.A_STLS
import moe.shizuku.manager.adb.AdbProtocol.A_STLS_VERSION
import moe.shizuku.manager.adb.AdbProtocol.A_VERSION
import moe.shizuku.manager.adb.AdbProtocol.A_WRTE
import java.io.Closeable
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.atomic.AtomicInteger
import javax.net.ssl.SSLSocket

private const val TAG = "AdbClient"
private const val MAX_OUTPUT_CHARS = 2 * 1024 * 1024

class AdbClient(
    private val host: String,
    private val port: Int,
    private val key: AdbKey,
    private val connectTimeoutMs: Int = 6_000,
    private val readTimeoutMs: Int = 12_000
) : Closeable {

    private var socket: Socket? = null
    private var plainInputStream: DataInputStream? = null
    private var plainOutputStream: DataOutputStream? = null

    private var useTls = false
    private var tlsSocket: SSLSocket? = null
    private var tlsInputStream: DataInputStream? = null
    private var tlsOutputStream: DataOutputStream? = null

    private val nextLocalId = AtomicInteger(1)

    private val inputStream: DataInputStream
        get() = (if (useTls) tlsInputStream else plainInputStream)
            ?: throw AdbException("AdbClient is not connected")
    private val outputStream: DataOutputStream
        get() = (if (useTls) tlsOutputStream else plainOutputStream)
            ?: throw AdbException("AdbClient is not connected")

    fun connect() {
        val sock = Socket()
        sock.tcpNoDelay = true
        sock.connect(InetSocketAddress(host, port), connectTimeoutMs)
        if (readTimeoutMs > 0) sock.soTimeout = readTimeoutMs
        socket = sock
        plainInputStream = DataInputStream(sock.getInputStream())
        plainOutputStream = DataOutputStream(sock.getOutputStream())

        try {
            write(A_CNXN, A_VERSION, A_MAXDATA, "host::")

            var message = read()
            if (message.command == A_STLS) {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
                    error("Connect to adb with TLS is not supported before Android 10")
                }
                write(A_STLS, A_STLS_VERSION, 0)

                val sslContext = key.sslContext
                val ssl = sslContext.socketFactory.createSocket(sock, host, port, true) as SSLSocket
                if (readTimeoutMs > 0) ssl.soTimeout = readTimeoutMs
                ssl.startHandshake()
                key.verifyOrPinPeerCertificate(ssl, host, port)
                Log.d(TAG, "TLS handshake succeeded")

                tlsSocket = ssl
                tlsInputStream = DataInputStream(ssl.inputStream)
                tlsOutputStream = DataOutputStream(ssl.outputStream)
                useTls = true

                message = read()
            } else if (message.command == A_AUTH) {
                if (message.arg0 != ADB_AUTH_TOKEN) error("Expected ADB_AUTH_TOKEN")
                write(A_AUTH, ADB_AUTH_SIGNATURE, 0, key.sign(message.data))

                message = read()
                if (message.command != A_CNXN) {
                    write(A_AUTH, ADB_AUTH_RSAPUBLICKEY, 0, key.adbPublicKey)
                    message = read()
                }
            }

            if (message.command != A_CNXN) error("Expected A_CNXN, got ${message.toStringShort()}")
        } catch (t: Throwable) {
            close()
            throw t
        }
    }

    /**
     * 打开任意 ADB 服务流（shell:/tcpip:/exec: 等），收集 UTF-8 输出直至远端关闭。
     */
    fun openService(destination: String, listener: ((ByteArray) -> Unit)? = null): String {
        val localId = nextLocalId.getAndIncrement()
        val sb = StringBuilder()
        var truncated = false
        write(A_OPEN, localId, 0, destination)

        var message = read()
        if (message.arg1 != localId) {
            error("Unexpected ADB stream id: expected=$localId, got=${message.arg1} (${message.toStringShort()})")
        }
        when (message.command) {
            A_OKAY -> {
                while (true) {
                    message = read()
                    if (message.arg1 != localId) {
                        error("Unexpected ADB stream id: expected=$localId, got=${message.arg1} (${message.toStringShort()})")
                    }
                    val remoteId = message.arg0
                    when (message.command) {
                        A_WRTE -> {
                            val bytes = message.data
                            if (message.dataLength > 0 && bytes != null) {
                                listener?.invoke(bytes)
                                if (!truncated) {
                                    val chunk = bytes.toString(Charsets.UTF_8)
                                    val remain = MAX_OUTPUT_CHARS - sb.length
                                    if (chunk.length <= remain) {
                                        sb.append(chunk)
                                    } else {
                                        if (remain > 0) sb.append(chunk, 0, remain)
                                        sb.append("\n[输出已达 2MB 上限并截断]")
                                        truncated = true
                                    }
                                }
                            }
                            write(A_OKAY, localId, remoteId)
                        }
                        A_CLSE -> {
                            write(A_CLSE, localId, remoteId)
                            break
                        }
                        else -> error("Expected A_WRTE or A_CLSE, got ${message.toStringShort()}")
                    }
                }
            }
            A_CLSE -> {
                write(A_CLSE, localId, message.arg0)
            }
            else -> error("Expected A_OKAY or A_CLSE, got ${message.toStringShort()}")
        }
        return sb.toString()
    }

    fun shellCommand(command: String, listener: ((ByteArray) -> Unit)? = null): String =
        openService("shell:$command", listener)

    /**
     * 通过原生 adbd `tcpip:<port>` 服务切换为持久 TCP/IP 模式（免 Root、免电脑，重启前断网仍可用）。
     */
    fun enableTcpIp(port: Int = 5555): String = openService("tcpip:$port")

    private fun write(command: Int, arg0: Int, arg1: Int, data: ByteArray? = null) =
        write(AdbMessage(command, arg0, arg1, data))

    private fun write(command: Int, arg0: Int, arg1: Int, data: String) =
        write(AdbMessage(command, arg0, arg1, data))

    private fun write(message: AdbMessage) {
        outputStream.write(message.toByteArray())
        outputStream.flush()
    }

    private fun read(): AdbMessage = AdbMessage.readFrom(inputStream)

    override fun close() {
        // 先关闭上层 TLS 流与 SSLSocket，再关闭底层明文流与 Socket
        runCatching { tlsInputStream?.close() }
        runCatching { tlsOutputStream?.close() }
        runCatching { tlsSocket?.close() }
        runCatching { plainInputStream?.close() }
        runCatching { plainOutputStream?.close() }
        runCatching { socket?.close() }
        tlsInputStream = null
        tlsOutputStream = null
        tlsSocket = null
        plainInputStream = null
        plainOutputStream = null
        socket = null
        useTls = false
    }
}
