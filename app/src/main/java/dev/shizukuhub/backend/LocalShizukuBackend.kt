package dev.shizukuhub.backend

import dev.shizukuhub.privileged.PrivilegedOps
import dev.shizukuhub.privileged.ShellFallbackPrivilegedOps
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import rikka.shizuku.Shizuku
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.util.concurrent.atomic.AtomicBoolean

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
            val out = BufferedReader(InputStreamReader(proc.inputStream)).use { it.readText() }
            val err = BufferedReader(InputStreamReader(proc.errorStream)).use { it.readText() }
            proc.waitFor()
            if (err.isNotBlank() && out.isBlank()) err else if (err.isNotBlank()) "$out\n$err" else out
        }.getOrElse {
            "错误：${it.message}"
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
            proc.waitFor() == 0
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
            proc.waitFor() == 0
        }.getOrDefault(false)
    }

    override fun close() = Unit
}

private class LocalShizukuShellSession : ShellSessionHandle {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val channel = Channel<String>(Channel.UNLIMITED)
    private val alive = AtomicBoolean(true)

    override val output: Flow<String> = channel.receiveAsFlow()
    override val isAlive: Boolean get() = alive.get()

    private val process: Process? = runCatching {
        if (Shizuku.pingBinder()) {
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
            scope.launch {
                runCatching {
                    val reader = InputStreamReader(process.inputStream, Charsets.UTF_8)
                    val buf = CharArray(2048)
                    while (alive.get()) {
                        val n = reader.read(buf)
                        if (n <= 0) break
                        channel.trySend(String(buf, 0, n))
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
        scope.launch {
            runCatching {
                process?.outputStream?.apply {
                    write(0x03)
                    flush()
                }
            }
        }
    }

    override fun close() {
        if (!alive.compareAndSet(true, false)) return
        runCatching { writer?.close() }
        runCatching { process?.destroy() }
        channel.close()
        scope.cancel()
    }
}
