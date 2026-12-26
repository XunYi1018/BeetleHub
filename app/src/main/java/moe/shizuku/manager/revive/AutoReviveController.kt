package moe.shizuku.manager.revive

import android.Manifest.permission.WRITE_SECURE_SETTINGS
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import android.provider.Settings
import android.util.Log
import com.topjohnwu.superuser.CallbackList
import com.topjohnwu.superuser.Shell
import dev.shizukuhub.backend.ShizukuShellHelper
import dev.shizukuhub.privileged.ShellFallbackPrivilegedOps
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import moe.shizuku.manager.BuildConfig
import moe.shizuku.manager.HubPrefs
import moe.shizuku.manager.LaunchMethod
import moe.shizuku.manager.adb.AdbClient
import moe.shizuku.manager.adb.AdbInvalidPairingCodeException
import moe.shizuku.manager.adb.AdbKey
import moe.shizuku.manager.adb.AdbMdns
import moe.shizuku.manager.adb.AdbPairingClient
import moe.shizuku.manager.adb.PreferenceAdbKeyStore
import moe.shizuku.manager.starter.Starter
import rikka.shizuku.Shizuku
import java.net.ConnectException
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

private const val TAG = "AutoRevive"
private const val LOCAL_TCPIP_PORT = 5555

data class RootStatus(
    val isRootGranted: Boolean,
    val suVersion: String = "",
    val detail: String = ""
)

/**
 * 虫枢全能启动与断网持久保活控制器：
 * 1. 优先离线探测本机 127.0.0.1:5555（重启前断开 Wi-Fi / 飞行模式依然可用）。
 * 2. 支持无线调试配对后一键通过原生 adbd `tcpip:5555` 完成免 Root 持久 ADB 授权激活。
 * 3. 支持完整的 libsu Root 授权探测、流式启动日志与停止服务。
 */
object AutoReviveController {

    private val reviving = AtomicBoolean(false)
    private val wifiCallbackRegistered = AtomicBoolean(false)

    fun hasWriteSecureSettings(context: Context): Boolean =
        context.checkSelfPermission(WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED

    fun isLocalTcpIp5555Listening(timeoutMs: Int = 250): Boolean {
        return runCatching {
            Socket().use { socket ->
                socket.connect(InetSocketAddress("127.0.0.1", LOCAL_TCPIP_PORT), timeoutMs)
            }
            true
        }.getOrDefault(false)
    }

    fun tryGrantWriteSecureSettingsViaShizuku(context: Context): Boolean {
        if (hasWriteSecureSettings(context)) return true
        if (!Shizuku.pingBinder()) return false
        return runCatching {
            val proc = ShizukuShellHelper.newProcess(
                arrayOf("sh", "-c", "pm grant ${BuildConfig.APPLICATION_ID} $WRITE_SECURE_SETTINGS"),
                null,
                null
            )
            proc.waitFor()
            hasWriteSecureSettings(context)
        }.getOrElse {
            Log.w(TAG, "Auto grant WRITE_SECURE_SETTINGS failed: ${it.message}")
            false
        }
    }

    fun probeRootStatus(): RootStatus {
        return runCatching {
            Shell.getCachedShell()?.let { cached ->
                if (!cached.isRoot) runCatching { cached.close() }
            }
            val shell = Shell.getShell()
            if (!shell.isRoot) {
                runCatching { shell.close() }
                return RootStatus(
                    isRootGranted = false,
                    suVersion = "",
                    detail = "未获授 Root：请在 KernelSU / Magisk 中为「虫枢」开启超级用户权限"
                )
            }
            val ver = Shell.cmd("su -v 2>/dev/null || id").exec().out.firstOrNull().orEmpty().trim()
            RootStatus(
                isRootGranted = true,
                suVersion = ver.ifBlank { "Root 已就绪" },
                detail = "已获得超级用户权限"
            )
        }.getOrElse {
            RootStatus(
                isRootGranted = false,
                suVersion = "",
                detail = "检测 Root 异常: ${it.message}"
            )
        }
    }

    fun startRoot(): Pair<Boolean, String> {
        return runCatching {
            Shell.getCachedShell()?.let { cached ->
                if (!cached.isRoot) runCatching { cached.close() }
            }
            if (!Shell.getShell().isRoot) {
                runCatching { Shell.getCachedShell()?.close() }
                return false to "未获得 Root 授权，请在 KernelSU / Magisk 中授权「虫枢」"
            }
            val result = Shell.cmd(Starter.internalCommand).exec()
            if (result.isSuccess) {
                HubPrefs.lastLaunchMethod = LaunchMethod.ROOT
                true to "已通过 Root 拉起 Shizuku"
            } else {
                false to "Root 启动失败: ${result.err.joinToString("\n").ifBlank { result.out.joinToString("\n") }}"
            }
        }.getOrElse {
            false to "Root 启动异常: ${it.message}"
        }
    }

    suspend fun startRootWithLogs(
        context: Context,
        onLog: (String) -> Unit
    ): Pair<Boolean, String> = withContext(Dispatchers.IO) {
        try {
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
                return@withContext false to tip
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

            val execResult = Shell.cmd(cmd).to(logCallback, logCallback).exec()
            onLog("> 退出码: ${execResult.code}")

            onLog("> 正在等待 Shizuku Binder 上线…")
            var online = false
            repeat(20) {
                if (Shizuku.pingBinder()) {
                    online = true
                    return@repeat
                }
                delay(200)
            }

            if (online) {
                HubPrefs.lastLaunchMethod = LaunchMethod.ROOT
                val wss = tryGrantWriteSecureSettingsViaShizuku(context)
                onLog("✓ Shizuku 服务已上线！UID=${runCatching { Shizuku.getUid() }.getOrDefault(-1)}")
                if (wss) {
                    onLog("✓ 已自动确保 WRITE_SECURE_SETTINGS 权限就绪")
                }
                true to "已通过 Root 成功激活 Shizuku"
            } else if (execResult.isSuccess) {
                onLog("! 命令执行成功但暂未收到 Binder，请稍候点击刷新")
                false to "命令已执行，等待服务绑定中"
            } else {
                val msg = "Root 启动失败（退出码 ${execResult.code}），请检查日志"
                onLog("✗ $msg")
                false to msg
            }
        } catch (e: Throwable) {
            val msg = "Root 启动异常: ${e.message}"
            onLog("✗ $msg")
            false to msg
        }
    }

    fun stopShizukuViaRoot(): Pair<Boolean, String> {
        return runCatching {
            Shell.getCachedShell()?.let { if (!it.isRoot) it.close() }
            if (!Shell.getShell().isRoot) return false to "需要 Root 权限才能强制停止服务"
            Shell.cmd("for p in \$(pidof shizuku_server 2>/dev/null); do kill \"\$p\" 2>/dev/null; done; pkill -x shizuku_server 2>/dev/null || true").exec()
            true to "已发送停止 shizuku_server 指令"
        }.getOrElse {
            false to "停止失败: ${it.message}"
        }
    }

    /**
     * 关闭网络调试 tcpip:5555（优先 Root，其次本机 ADB `usb:`，最后尝试 Shizuku shell）。
     * 注意：`adbd tcpip:5555` 实际监听 `0.0.0.0:5555`（全网卡可达），停用后仅保留 USB 调试模式。
     */
    fun disableTcpIp5555(context: Context): Pair<Boolean, String> {
        // 1) 优先尝试 Root 直接将 service.adb.tcp.port 设为 -1 并重启 adbd
        val rootOk = runCatching {
            Shell.getCachedShell()?.let { if (!it.isRoot) it.close() }
            if (Shell.getShell().isRoot) {
                val r = Shell.cmd("setprop service.adb.tcp.port -1 && stop adbd && start adbd").exec()
                r.isSuccess
            } else {
                false
            }
        }.getOrDefault(false)
        if (rootOk) {
            HubPrefs.persistentTcpIpActivated = false
            return true to "已通过 Root 关闭网络调试端口 (5555)"
        }

        // 2) 若 5555 在监听，经本机 ADB 发送原生 usb: 服务关闭 TCP 监听
        if (isLocalTcpIp5555Listening()) {
            val usbOk = runCatching {
                val key = AdbKey(PreferenceAdbKeyStore(HubPrefs.prefs), "beetlehub")
                AdbClient("127.0.0.1", LOCAL_TCPIP_PORT, key, connectTimeoutMs = 3_000, readTimeoutMs = 6_000).use { client ->
                    client.connect()
                    client.openService("usb:")
                }
                true
            }.getOrDefault(false)
            if (usbOk) {
                HubPrefs.persistentTcpIpActivated = false
                return true to "已关闭网络调试端口 (5555)，恢复 USB 模式"
            }
        }

        // 3) 若具备 Shizuku 权限，尝试通过 Shizuku shell 执行 setprop 关闭（部分 ROM 需 root/adbd 权限）
        if (Shizuku.pingBinder()) {
            val shizukuOut = runCatching {
                val proc = ShizukuShellHelper.newProcess(
                    arrayOf("sh", "-c", "setprop service.adb.tcp.port -1"),
                    null,
                    null
                )
                proc.waitFor() == 0
            }.getOrDefault(false)
            if (shizukuOut && !isLocalTcpIp5555Listening()) {
                HubPrefs.persistentTcpIpActivated = false
                return true to "已关闭网络调试端口 (5555)"
            }
        }

        return if (!isLocalTcpIp5555Listening()) {
            HubPrefs.persistentTcpIpActivated = false
            true to "当前 5555 端口未在监听"
        } else {
            false to "未能关闭 5555 端口（重启设备或连接电脑执行 adb usb 可关闭）"
        }
    }

    suspend fun reviveViaLocalTcpIp5555(
        context: Context,
        onLog: ((String) -> Unit)? = null
    ): Pair<Boolean, String> = withContext(Dispatchers.IO) {
        if (!isLocalTcpIp5555Listening()) {
            return@withContext false to "本机 127.0.0.1:5555 未在监听"
        }
        runCatching {
            onLog?.invoke("> 检测到本机离线 127.0.0.1:5555，正在静默连接…")
            val key = AdbKey(PreferenceAdbKeyStore(HubPrefs.prefs), "beetlehub")
            AdbClient("127.0.0.1", LOCAL_TCPIP_PORT, key, connectTimeoutMs = 3_000, readTimeoutMs = 8_000).use { client ->
                client.connect()
                if (!Shizuku.pingBinder()) {
                    onLog?.invoke("> 通过离线 ADB 启动 Shizuku…")
                    client.shellCommand(Starter.internalCommand) { bytes ->
                        val t = bytes.toString(Charsets.UTF_8).trim()
                        if (t.isNotEmpty()) onLog?.invoke(t)
                    }
                }
            }
            repeat(15) {
                if (Shizuku.pingBinder()) {
                    tryGrantWriteSecureSettingsViaShizuku(context)
                    return@repeat
                }
                delay(200)
            }
            HubPrefs.persistentTcpIpActivated = true
            HubPrefs.lastLaunchMethod = LaunchMethod.ADB
            onLog?.invoke("✓ 离线 127.0.0.1:5555 验证成功（断网 / 飞行模式可用）")
            true to "已通过离线 127.0.0.1:5555 完成连接与激活"
        }.getOrElse { err ->
            val msg = "离线 5555 认证失败: ${err.message}"
            onLog?.invoke("✗ $msg")
            false to msg
        }
    }

    /**
     * 一键完成断网持久 ADB 授权激活（免 Root、免电脑）：
     * - 已有 127.0.0.1:5555 -> 直接验证并拉起 Shizuku；
     * - 已有 Root -> 切 adbd tcpip 5555 并验证握手；
     * - 非 Root -> 经已配对的无线调试 TLS 连接发送原生 `A_OPEN("tcpip:5555")`，
     *   然后回连 127.0.0.1:5555 完成 RSA 静默验证，确保重启前即使断网也持续可用！
     */
    suspend fun activatePersistentTcpIp5555WithLogs(
        context: Context,
        onLog: (String) -> Unit
    ): Pair<Boolean, String> = withContext(Dispatchers.IO) {
        if (!reviving.compareAndSet(false, true)) {
            val msg = "正在执行激活任务，请稍候…"
            onLog("! $msg")
            return@withContext false to msg
        }

        val cr = context.contentResolver
        val hasWss = hasWriteSecureSettings(context)
        val prevWifiAdb = runCatching {
            Settings.Global.getInt(cr, "adb_wifi_enabled", 0)
        }.getOrDefault(0)
        var success = false
        var finalMsg = "未完成 5555 持久激活"

        try {
            // 1) 若 5555 已在监听且密钥匹配，直接成功
            if (isLocalTcpIp5555Listening()) {
                val (ok, msg) = reviveViaLocalTcpIp5555(context, onLog)
                if (ok) {
                    success = true
                    finalMsg = "本机离线 127.0.0.1:5555 已就绪（重启前断网可用）"
                    return@withContext true to finalMsg
                }
            }

            // 2) 若有 Root 授权，直接用 setprop 重启 adbd 到 5555
            val root = probeRootStatus()
            if (root.isRootGranted) {
                onLog("> 检测到 Root (${root.suVersion})，正在开启本机 tcpip:5555…")
                Shell.cmd("setprop service.adb.tcp.port 5555 && stop adbd && start adbd").exec()
                delay(900)
                val (ok, msg) = reviveViaLocalTcpIp5555(context, onLog)
                if (ok) {
                    success = true
                    finalMsg = "已通过 Root 开启持久 5555（断网可用）"
                    return@withContext true to finalMsg
                }
                onLog("! Root 方式验证未通过：$msg，尝试无线调试通道…")
            }

            // 3) 非 Root：通过无线调试 TLS 连接发送原生 tcpip:5555
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
                finalMsg = "非 Root 一键激活需要 Android 11+ 无线调试"
                onLog("✗ $finalMsg")
                return@withContext false to finalMsg
            }

            if (hasWss) {
                onLog("> 已具备 WRITE_SECURE_SETTINGS，正在临时开启无线调试…")
                runCatching {
                    Settings.Global.putInt(cr, "adb_wifi_enabled", 1)
                    Settings.Global.putInt(cr, Settings.Global.ADB_ENABLED, 1)
                }
            }

            onLog("> 正在通过 mDNS 探测本机无线调试端口…")
            val latch = CountDownLatch(1)
            val handled = AtomicBoolean(false)
            val foundPortRef = AtomicInteger(-1)
            val mdns = AdbMdns(context, AdbMdns.TLS_CONNECT, localOnly = true) { svc ->
                val p = svc?.port ?: -1
                if (p > 0 && handled.compareAndSet(false, true)) {
                    foundPortRef.set(p)
                    latch.countDown()
                }
            }
            mdns.start()
            latch.await(8, TimeUnit.SECONDS)
            mdns.stop()

            val foundPort = foundPortRef.get()
            if (foundPort <= 0) {
                finalMsg = if (hasWss) {
                    "未发现无线调试端口：请确认已连接 Wi-Fi 且已完成一次无线调试配对"
                } else {
                    "未发现无线调试端口：请先完成一次「无线配对」并保持无线调试开启"
                }
                onLog("✗ $finalMsg")
                return@withContext false to finalMsg
            }

            onLog("✓ 发现无线调试端口 $foundPort，正在建立 TLS 会话…")
            val key = AdbKey(PreferenceAdbKeyStore(HubPrefs.prefs), "beetlehub")
            val tcpIpReply = AdbClient("127.0.0.1", foundPort, key).use { client ->
                client.connect()
                if (!Shizuku.pingBinder()) {
                    onLog("> 正在启动 Shizuku 核心…")
                    client.shellCommand(Starter.internalCommand) { bytes ->
                        val t = bytes.toString(Charsets.UTF_8).trim()
                        if (t.isNotEmpty()) onLog(t)
                    }
                }
                onLog("> 发送原生 ADB 指令：tcpip:5555 …")
                client.enableTcpIp(LOCAL_TCPIP_PORT)
            }
            if (tcpIpReply.isNotBlank()) onLog("  adbd: ${tcpIpReply.trim()}")

            onLog("> 等待 adbd 重启监听 127.0.0.1:5555 …")
            delay(1000)
            var verified = false
            repeat(4) {
                val (ok, _) = reviveViaLocalTcpIp5555(context, if (it == 0) onLog else null)
                if (ok) {
                    verified = true
                    return@repeat
                }
                delay(500)
            }

            if (verified) {
                success = true
                HubPrefs.persistentTcpIpActivated = true
                HubPrefs.lastLaunchMethod = LaunchMethod.ADB
                finalMsg = "激活成功！重启前即使断网 / 开飞行模式，本机 ADB 与 Shizuku 依旧可用"
                onLog("✓ $finalMsg")
            } else {
                finalMsg = "已发送 tcpip:5555，但暂未收到 127.0.0.1:5555 响应，请稍候点击刷新重试"
                onLog("! $finalMsg")
            }
        } catch (e: Throwable) {
            finalMsg = "激活异常: ${e.message}"
            onLog("✗ $finalMsg")
            Log.e(TAG, finalMsg, e)
        } finally {
            if (success && hasWriteSecureSettings(context) && HubPrefs.autoDisableWifiAdbAfterStart && prevWifiAdb == 0) {
                onLog("> 正在自动关闭无线调试开关（5555 离线通道不受影响）…")
                runCatching { Settings.Global.putInt(cr, "adb_wifi_enabled", 0) }
            }
            reviving.set(false)
        }
        success to finalMsg
    }

    suspend fun pairLocalDirect(
        context: Context,
        port: Int,
        code: String
    ): Pair<Boolean, String> = withContext(Dispatchers.IO) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            return@withContext false to "无线调试配对需要 Android 11+"
        }
        val digits = code.filter { it.isDigit() }
        if (port !in 1..65535 || digits.length < 4) {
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

    suspend fun reviveViaWirelessAdb(
        context: Context,
        timeoutSec: Long = 10L
    ): Pair<Boolean, String> = withContext(Dispatchers.IO) {
        // 1) 优先尝试离线 127.0.0.1:5555（无需 Wi-Fi / 断网秒复活）
        if (isLocalTcpIp5555Listening()) {
            val (ok, msg) = reviveViaLocalTcpIp5555(context)
            if (ok) return@withContext true to msg
        }

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            return@withContext false to "无线调试自动复活需要 Android 11+"
        }
        if (!reviving.compareAndSet(false, true)) {
            return@withContext false to "正在尝试无线连接启动中…"
        }

        val cr = context.contentResolver
        val hasWss = hasWriteSecureSettings(context)
        val prevWifiAdb = runCatching {
            Settings.Global.getInt(cr, "adb_wifi_enabled", 0)
        }.getOrDefault(0)
        val startedRef = AtomicBoolean(false)
        val tcpIpEnabledRef = AtomicBoolean(false)
        val lastMessageRef = AtomicReference(
            if (hasWss) {
                "未发现本机无线调试端口（请确保已连接 Wi-Fi 且已配对）"
            } else {
                "未发现本机无线调试端口（未授予 WRITE_SECURE_SETTINGS，请先手动开启无线调试）"
            }
        )

        try {
            if (hasWss) {
                runCatching {
                    Settings.Global.putInt(cr, "adb_wifi_enabled", 1)
                    Settings.Global.putInt(cr, Settings.Global.ADB_ENABLED, 1)
                }
            }

            val latch = CountDownLatch(1)
            val handled = AtomicBoolean(false)
            val mdns = AdbMdns(context, AdbMdns.TLS_CONNECT, localOnly = true) { svc ->
                val port = svc?.port ?: -1
                if (port <= 0 || !handled.compareAndSet(false, true)) return@AdbMdns
                runCatching {
                    val keyStore = PreferenceAdbKeyStore(HubPrefs.prefs)
                    val key = AdbKey(keyStore, "beetlehub")
                    AdbClient("127.0.0.1", port, key).use { client ->
                        client.connect()
                        client.shellCommand(Starter.internalCommand) { bytes ->
                            val txt = bytes.toString(Charsets.UTF_8)
                            if (txt.contains("info:")) Log.d(TAG, txt.trim())
                        }
                        if (HubPrefs.autoEnableTcpIp5555) {
                            runCatching {
                                client.enableTcpIp(LOCAL_TCPIP_PORT)
                                tcpIpEnabledRef.set(true)
                            }
                        }
                    }
                    HubPrefs.lastLaunchMethod = LaunchMethod.ADB
                    startedRef.set(true)
                    lastMessageRef.set(
                        if (tcpIpEnabledRef.get()) {
                            "已拉起 Shizuku 并开启网络调试 5555（0.0.0.0:5555 局域网可达）"
                        } else {
                            "已通过无线调试拉起 Shizuku（端口 $port）"
                        }
                    )
                }.onFailure { err ->
                    val errMsg = "连接本机无线调试失败: ${err.message}"
                    lastMessageRef.set(errMsg)
                    Log.w(TAG, errMsg, err)
                }
                latch.countDown()
            }
            mdns.start()
            latch.await(timeoutSec, TimeUnit.SECONDS)
            mdns.stop()

            if (startedRef.get()) {
                repeat(15) {
                    if (Shizuku.pingBinder()) {
                        tryGrantWriteSecureSettingsViaShizuku(context)
                        return@repeat
                    }
                    delay(200)
                }
                if (tcpIpEnabledRef.get()) {
                    delay(800)
                    val (ok5555, _) = reviveViaLocalTcpIp5555(context)
                    if (ok5555) HubPrefs.persistentTcpIpActivated = true
                }
            }
        } catch (e: Throwable) {
            val errMsg = "无线启动异常: ${e.message}"
            lastMessageRef.set(errMsg)
            Log.e(TAG, errMsg, e)
        } finally {
            if (hasWss && HubPrefs.autoDisableWifiAdbAfterStart && prevWifiAdb == 0) {
                runCatching { Settings.Global.putInt(cr, "adb_wifi_enabled", 0) }
            }
            reviving.set(false)
        }
        startedRef.get() to lastMessageRef.get()
    }

    fun registerWifiAutoRevive(context: Context) {
        if (!wifiCallbackRegistered.compareAndSet(false, true)) return
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: run {
            wifiCallbackRegistered.set(false)
            return
        }
        val request = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .build()
        runCatching {
            cm.registerNetworkCallback(request, object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    if (!HubPrefs.autoReviveEnabled) return
                    if (Shizuku.pingBinder()) return
                    CoroutineScope(Dispatchers.IO).launch {
                        if (isLocalTcpIp5555Listening()) {
                            val (ok, _) = reviveViaLocalTcpIp5555(context.applicationContext)
                            if (ok) return@launch
                        }
                        when (HubPrefs.lastLaunchMethod) {
                            LaunchMethod.ROOT -> startRoot()
                            LaunchMethod.ADB -> {
                                if (hasWriteSecureSettings(context)) {
                                    reviveViaWirelessAdb(context.applicationContext)
                                }
                            }
                            LaunchMethod.UNKNOWN -> Unit
                        }
                    }
                }
            })
        }.onFailure {
            wifiCallbackRegistered.set(false)
        }
    }

    fun runDirectLocalShell(command: String): String =
        ShellFallbackPrivilegedOps.runLocalSh(command)
}
