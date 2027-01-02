package moe.shizuku.manager.starter

import android.content.Context
import android.os.Build
import android.util.Log
import com.topjohnwu.superuser.CallbackList
import com.topjohnwu.superuser.Shell
import dev.shizukuhub.backend.DeviceManager
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import moe.shizuku.manager.BuildConfig
import moe.shizuku.manager.HubPrefs
import moe.shizuku.manager.adb.*
import moe.shizuku.manager.oem.OemDebugNavigator
import rikka.shizuku.Shizuku
import java.net.ConnectException

private const val TAG = "LocalActivation"

internal suspend fun launchAndVerify(
    online: () -> Boolean,
    launch: suspend () -> Unit,
    attempts: Int = 30,
    pause: suspend () -> Unit = { delay(200) }
): Boolean {
    if (online()) return true
    launch()
    repeat(attempts) {
        if (online()) return true
        pause()
    }
    return online()
}

object LocalActivation {
    private val gate = Mutex()
    private val _progress = MutableStateFlow<String?>(null)
    val progress = _progress.asStateFlow()

    private suspend fun exclusive(block: suspend () -> Pair<Boolean, String>): Pair<Boolean, String> =
        withContext(Dispatchers.IO) {
            if (!gate.tryLock()) return@withContext false to "本机连接正在处理中"
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                false to (e.message ?: "连接失败，请检查无线调试或重新配对")
            } finally {
                _progress.value = null
                gate.unlock()
            }
        }

    private suspend fun discover(context: Context): Int {
        val port = CompletableDeferred<Int>()
        val discovery = AdbMdns(context, AdbMdns.TLS_CONNECT, localOnly = true) { service ->
            if (service != null && service.port in 1..65535) port.complete(service.port)
        }
        try {
            discovery.start()
            return withTimeoutOrNull(8000L) { port.await() }
                ?: error("未找到本机 ADB。请打开无线调试，或手动填写连接端口。")
        } finally {
            discovery.stop()
        }
    }

    suspend fun wireless(
        context: Context,
        pairPort: Int? = null,
        code: String = "",
        connectPort: Int? = null,
        toolsOnly: Boolean = false
    ): Pair<Boolean, String> = exclusive {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return@exclusive false to "无线调试需要 Android 11 或更高版本"
        if (pairPort != null) {
            _progress.value = "正在配对本机"
            val result = pairLocalDirect(pairPort, code)
            if (!result.first) return@exclusive result
            HubPrefs.paired = true
        }
        if (!toolsOnly && Shizuku.pingBinder()) {
            DeviceManager.preferShizuku()
            val snapshot = OemDebugNavigator.readSnapshot(context)
            val uid = runCatching { Shizuku.getUid() }.getOrDefault(2000).let { if (it >= 0) it else 2000 }
            val advice = evaluateShizukuPersistence(
                shizukuRunning = true,
                shizukuUid = uid,
                usbDebugEnabled = snapshot.usbDebugEnabled,
                wirelessDebugEnabled = snapshot.wirelessDebugEnabled
            )
            val msg = if (advice.needsUsbDebugWarning) advice.activationSuccessMessage else "Shizuku 已运行"
            return@exclusive true to msg
        }
        val active = DeviceManager.localAdb()
        val port = connectPort ?: active?.port ?: run {
            _progress.value = "正在查找本机 ADB 连接端口"
            discover(context)
        }
        require(port in 1..65535 && port != pairPort) { "请使用无线调试首页的连接端口" }
        _progress.value = "正在连接本机 ADB"
        if (toolsOnly) {
            DeviceManager.selectLocalAdb(context, port)
            HubPrefs.paired = true
            return@exclusive true to "已连接本机 ADB，可直接使用应用和终端"
        }
        val session = active?.takeIf { it.port == port } ?: DeviceManager.openLocalAdb(context, port)
        try {
            HubPrefs.paired = true
            val ready = launchAndVerify({ Shizuku.pingBinder() }, {
                _progress.value = "ADB 已连接，正在启动 Shizuku"
                val output = session.exec(Starter.internalCommand)
                if (!Shizuku.pingBinder()) {
                    when {
                        output.startsWith("错误：") -> error(output.take(160))
                        output.contains("fatal:", ignoreCase = true) -> {
                            val fatalLine = output.lineSequence()
                                .firstOrNull { it.contains("fatal:", ignoreCase = true) }
                                ?.trim()
                                .orEmpty()
                            error(fatalLine.ifBlank { output.trim() }.take(160))
                        }
                    }
                }
                _progress.value = "正在确认 Shizuku 服务"
            })
            if (!ready) return@exclusive false to "ADB 已连接，Shizuku 尚未就绪。请检查系统调试授权后重试。"
            DeviceManager.preferShizuku()
            val snapshot = OemDebugNavigator.readSnapshot(context)
            val uid = runCatching { Shizuku.getUid() }.getOrDefault(2000).let { if (it == 0) 0 else 2000 }
            true to evaluateShizukuPersistence(
                shizukuRunning = true,
                shizukuUid = uid,
                usbDebugEnabled = snapshot.usbDebugEnabled,
                wirelessDebugEnabled = snapshot.wirelessDebugEnabled
            ).activationSuccessMessage
        } finally {
            if (session !== active) session.close()
        }
    }

    suspend fun startRootWithLogs(onLog: (String) -> Unit): Pair<Boolean, String> = exclusive {
        _progress.value = "正在请求 Root 启动"
        if (Shizuku.pingBinder()) return@exclusive true to "Shizuku 已运行"
        onLog("> 正在检查 Root Shell…")
        Shell.getCachedShell()?.let { cached ->
            if (!cached.isRoot) {
                onLog("> 清理旧的非 Root Shell 缓存…")
                runCatching { cached.close() }
            }
        }
        val shell = Shell.getShell()
        if (!shell.isRoot) {
            runCatching { shell.close() }
            val tip = "未获得 Root 授权：请在 KernelSU / Magisk 管理器中为「虫枢 (${BuildConfig.APPLICATION_ID})」授予超级用户权限后重试"
            onLog("✗ $tip")
            return@exclusive false to tip
        }

        val idLine = Shell.cmd("id").exec().out.joinToString(" ").trim()
        val suVer = Shell.cmd("su -v 2>/dev/null || echo unknown").exec().out.firstOrNull().orEmpty().trim()
        onLog("✓ 已获得 Root 权限 ($suVer)")
        if (idLine.isNotBlank()) onLog("  $idLine")

        val cmd = Starter.internalCommand
        onLog("> 执行: $cmd")

        val logCallback = object : CallbackList<String>() {
            override fun onAddElement(s: String?) {
                if (!s.isNullOrBlank()) onLog(s)
            }
        }

        val ready = launchAndVerify({ Shizuku.pingBinder() }, {
            val result = Shell.cmd(cmd).to(logCallback, logCallback).exec()
            onLog("退出码 ${result.code}，正在确认服务")
        })
        if (ready) DeviceManager.preferShizuku()
        val message = if (ready) "Shizuku 已启动" else "未收到 Shizuku 服务响应"
        onLog(message)
        ready to message
    }

    private suspend fun pairLocalDirect(
        port: Int,
        code: String
    ): Pair<Boolean, String> = withContext(Dispatchers.IO) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            return@withContext false to "无线调试配对需要 Android 11+"
        }
        val digits = code.filter { it.isDigit() }
        if (port !in 1..65535 || digits.length != 6) {
            return@withContext false to "请输入有效的配对端口与 6 位配对码"
        }
        runCatching {
            val key = AdbKey(PreferenceAdbKeyStore(HubPrefs.prefs), "beetlehub")
            AdbPairingClient("127.0.0.1", port, digits, key).use { client ->
                val ok = client.start()
                if (ok) true to "配对成功！" else false to "配对未完成，请核对配对码"
            }
        }.getOrElse { err ->
            val reason = when (err) {
                is AdbInvalidPairingCodeException -> "配对码错误或已过期"
                is ConnectException -> "无法连接到本机配对端口 $port，请确认配对弹窗处于打开状态"
                else -> err.message ?: "配对异常"
            }
            Log.w(TAG, "pairLocalDirect failed: $reason", err)
            false to reason
        }
    }
}
