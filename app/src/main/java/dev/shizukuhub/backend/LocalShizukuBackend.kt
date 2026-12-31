package dev.shizukuhub.backend

import dev.shizukuhub.privileged.PrivilegedOps
import dev.shizukuhub.privileged.ShellFallbackPrivilegedOps
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import rikka.shizuku.Shizuku
import rikka.shizuku.ShizukuRemoteProcess
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.lang.reflect.InvocationTargetException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

private const val EXEC_TIMEOUT_SEC = 30L
private const val PUSH_TIMEOUT_SEC = 120L
private const val MAX_EXEC_STREAM_BYTES = 2 * 1024 * 1024
private const val MAX_SHELL_CHUNK_CHARS = 4096

internal fun formatBackendError(t: Throwable): String {
    val causeMsg = (t as? InvocationTargetException)?.targetException?.message
        ?: t.cause?.message
        ?: t.message
        ?: t.javaClass.simpleName
    return "错误：$causeMsg"
}

internal fun readStreamBounded(stream: InputStream, maxBytes: Int = MAX_EXEC_STREAM_BYTES): String {
    val out = ByteArrayOutputStream()
    val buf = ByteArray(8192)
    var truncated = false
    while (true) {
        val n = stream.read(buf)
        if (n <= 0) break
        val remain = maxBytes - out.size()
        if (remain > 0) {
            out.write(buf, 0, minOf(n, remain))
        }
        if (n > remain) {
            truncated = true
            // 丢弃剩余数据以免子进程阻塞在管道写端
            while (stream.read(buf) > 0) {
                // drain
            }
            break
        }
    }
    val text = out.toString(Charsets.UTF_8.name())
    return if (truncated) "$text\n[输出超过上限，已截断]" else text
}

internal fun runProcessWithTimeout(
    proc: ShizukuRemoteProcess,
    timeoutSec: Long = EXEC_TIMEOUT_SEC,
    maxBytes: Int = MAX_EXEC_STREAM_BYTES
): String {
    val stdout = proc.inputStream
    val stderr = proc.errorStream
    val outRef = AtomicReference("")
    val errRef = AtomicReference("")
    val outErrRef = AtomicReference<Throwable?>(null)
    val outThread = Thread({
        runCatching {
            stdout.use { outRef.set(readStreamBounded(it, maxBytes)) }
        }.onFailure {
            outErrRef.set(it)
        }
    }, "sh-stdout").apply { isDaemon = true; start() }
    val errThread = Thread({
        runCatching {
            stderr.use { errRef.set(readStreamBounded(it, maxBytes)) }
        }
    }, "sh-stderr").apply { isDaemon = true; start() }

    val finished = try {
        // 让服务端等待。Process 默认实现轮询 exitValue，跨 Binder 无法保留进程未退出时的异常类型。
        proc.waitForTimeout(timeoutSec, TimeUnit.SECONDS)
    } catch (e: InterruptedException) {
        Thread.currentThread().interrupt()
        runCatching { proc.destroyForcibly() }
        runCatching { stdout.close() }
        runCatching { stderr.close() }
        outThread.join(300)
        errThread.join(300)
        return "错误：命令执行被中断"
    }

    if (!finished) {
        runCatching { proc.destroyForcibly() }
        runCatching { stdout.close() }
        runCatching { stderr.close() }
        outThread.join(500)
        errThread.join(500)
        return "错误：命令执行超时 (${timeoutSec}s)"
    }

    outThread.join(3_000)
    errThread.join(3_000)
    val outText = outRef.get()
    val errText = errRef.get()
    val outError = outErrRef.get()
    if (outText.isBlank() && errText.isBlank() && outError != null) {
        return "错误：读取输出失败: ${outError.message ?: outError.javaClass.simpleName}"
    }
    return if (errText.isNotBlank() && outText.isBlank()) errText
    else if (errText.isNotBlank()) "$outText\n$errText"
    else outText
}

/**
 * 本机后端：优先通过 Shizuku Binder（uid=2000）执行特权操作与交互 Shell。
 * （后续迭代可将 PrivilegedOps 无缝升级为 Shizuku UserService 以直通 Hidden API。）
 */
class LocalShizukuBackend : DeviceBackend {
    override val id: String = "local"
    override val name: String = "本机（Shizuku 直通）"
    override val kind: BackendKind = BackendKind.LOCAL_SHIZUKU
    override val isConnected: Boolean get() = Shizuku.pingBinder()

    private val ops: PrivilegedOps = ShellFallbackPrivilegedOps { cmd -> exec(cmd) }

    override fun privilegedOps(): PrivilegedOps = ops

    override fun exec(command: String): String {
        if (!Shizuku.pingBinder()) {
            return "错误：Shizuku 服务未启动"
        }
        return runCatching {
            val proc = ShizukuShellHelper.newProcess(arrayOf("sh", "-c", command), null, null)
            runProcessWithTimeout(proc, timeoutSec = EXEC_TIMEOUT_SEC)
        }.getOrElse {
            formatBackendError(it)
        }
    }

    override fun openShell(): ShellSessionHandle = LocalShizukuShellSession()

    override fun pushBytes(remotePath: String, bytes: ByteArray): Boolean {
        if (!Shizuku.pingBinder()) return false
        return runCatching {
            val quoted = ShellFallbackPrivilegedOps.shellQuote(remotePath)
            val proc = ShizukuShellHelper.newProcess(
                arrayOf("sh", "-c", "cat > $quoted && chmod 644 $quoted"),
                null,
                null
            )
            proc.outputStream.use { out ->
                out.write(bytes)
                out.flush()
            }
            if (!proc.waitForTimeout(PUSH_TIMEOUT_SEC, TimeUnit.SECONDS)) {
                runCatching { proc.destroyForcibly() }
                return false
            }
            proc.exitValue() == 0
        }.getOrDefault(false)
    }

    override fun pushFile(remotePath: String, localFile: File): Boolean {
        if (!Shizuku.pingBinder() || !localFile.isFile) return false
        return runCatching {
            val quoted = ShellFallbackPrivilegedOps.shellQuote(remotePath)
            val proc = ShizukuShellHelper.newProcess(
                arrayOf("sh", "-c", "cat > $quoted && chmod 644 $quoted"),
                null,
                null
            )
            // 流式写入管道，既规避 uid=2000 无权读取 App 私有目录，又彻底避免大 APK OOM
            localFile.inputStream().buffered(64 * 1024).use { input ->
                proc.outputStream.buffered(64 * 1024).use { out ->
                    input.copyTo(out, bufferSize = 64 * 1024)
                    out.flush()
                }
            }
            if (!proc.waitForTimeout(PUSH_TIMEOUT_SEC, TimeUnit.SECONDS)) {
                runCatching { proc.destroyForcibly() }
                return false
            }
            proc.exitValue() == 0
        }.getOrDefault(false)
    }

    override fun close() = Unit
}

private class LocalShizukuShellSession : ShellSessionHandle {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val channel = Channel<String>(
        capacity = 512,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    private val alive = AtomicBoolean(true)

    override val output: Flow<String> = channel.receiveAsFlow()
    override val isAlive: Boolean get() = alive.get()

    private val isShizukuShell: Boolean = Shizuku.pingBinder()

    private val process: Process? = runCatching {
        if (isShizukuShell) {
            ShizukuShellHelper.newProcess(arrayOf("sh"), null, null)
        } else {
            ProcessBuilder("sh").redirectErrorStream(true).start()
        }
    }.getOrNull()

    private val writer: OutputStreamWriter? = process?.outputStream?.let { OutputStreamWriter(it, Charsets.UTF_8) }

    init {
        if (process == null) {
            alive.set(false)
            channel.trySend("无法启动 Shell 进程\n")
            channel.close()
        } else {
            if (!isShizukuShell) {
                channel.trySend("[已降级：应用沙盒 Shell（无 Shizuku 特权）]\n")
            }
            scope.launch {
                runCatching {
                    val reader = InputStreamReader(process.inputStream, Charsets.UTF_8)
                    val buf = CharArray(2048)
                    while (alive.get()) {
                        val n = reader.read(buf)
                        if (n <= 0) break
                        val chunk = if (n > MAX_SHELL_CHUNK_CHARS) {
                            String(buf, 0, MAX_SHELL_CHUNK_CHARS)
                        } else {
                            String(buf, 0, n)
                        }
                        channel.trySend(chunk)
                    }
                }
                alive.set(false)
                channel.close()
            }
            scope.launch {
                runCatching {
                    val errReader = InputStreamReader(process.errorStream, Charsets.UTF_8)
                    val buf = CharArray(1024)
                    while (alive.get()) {
                        val n = errReader.read(buf)
                        if (n <= 0) break
                        channel.trySend(String(buf, 0, n))
                    }
                }
            }
        }
    }

    override fun sendCommand(command: String) {
        scope.launch {
            runCatching {
                writer?.apply {
                    write(if (command.endsWith('\n')) command else "$command\n")
                    flush()
                }
            }.onFailure {
                channel.trySend("\n[写入失败: ${it.message}]\n")
            }
        }
    }

    override fun sendCtrlC() {
        // 本机 sh 通过普通管道连接而非 PTY，写入 0x03 字节无法发送 SIGINT
        channel.trySend("\n[提示：本机非 PTY 管道不支持 Ctrl+C 中断信号，如需中止卡住的命令请点击「重连」重置会话]\n")
    }

    override fun close() {
        if (!alive.compareAndSet(true, false)) return
        runCatching { writer?.close() }
        runCatching { process?.destroy() }
        runCatching { process?.destroyForcibly() }
        channel.close()
        scope.cancel()
    }
}
