package moe.shizuku.manager.ui

import android.Manifest
import android.app.Application
import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.shizukuhub.backend.DeviceBackend
import dev.shizukuhub.backend.DeviceManager
import dev.shizukuhub.backend.ShellSessionHandle
import dev.shizukuhub.privileged.ApkInstallRequest
import dev.shizukuhub.privileged.AppDetail
import dev.shizukuhub.privileged.AppOpMode
import dev.shizukuhub.privileged.AppSummary
import dev.shizukuhub.privileged.ShellFallbackPrivilegedOps
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import moe.shizuku.manager.HubPrefs
import moe.shizuku.manager.QuickScript
import moe.shizuku.manager.SavedDevice
import moe.shizuku.manager.ThemeMode
import moe.shizuku.manager.adb.AdbKey
import moe.shizuku.manager.adb.AdbMdns
import moe.shizuku.manager.adb.AdbPairingClient
import moe.shizuku.manager.adb.AdbPairingService
import moe.shizuku.manager.adb.DiscoveredAdbService
import moe.shizuku.manager.adb.PreferenceAdbKeyStore
import moe.shizuku.manager.authorization.AuthorizationManager
import moe.shizuku.manager.oem.DebugSetupSnapshot
import moe.shizuku.manager.oem.OemDebugNavigator
import moe.shizuku.manager.revive.AutoReviveController
import rikka.shizuku.Shizuku
import java.io.File
import java.text.Collator
import java.util.Locale
import java.util.UUID
import java.util.zip.ZipInputStream

data class ShizukuAppAuth(
    val packageName: String,
    val label: String,
    val uid: Int,
    val granted: Boolean
)

data class HubUiState(
    val shizukuRunning: Boolean = false,
    val shizukuUid: Int = -1,
    val shizukuApiVersion: Int = -1,
    val shizukuSeLinux: String = "",
    val tcpIp5555Alive: Boolean = false,
    val hasWriteSecureSettings: Boolean = false,
    val notificationPermissionGranted: Boolean = true,
    val installedAppsPermissionGranted: Boolean = true,
    val supportsRuntimeInstalledAppsPerm: Boolean = false,
    val rootGranted: Boolean = false,
    val rootVersion: String = "",
    val rootDetail: String = "正在检测 Root 状态…",
    val debugSnapshot: DebugSetupSnapshot,
    val autoReviveEnabled: Boolean = true,
    val autoDisableWifiAdb: Boolean = true,
    val autoEnableTcpIp5555: Boolean = true,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val discoveredPairingPort: Int? = null,
    val pairingStatus: String? = null,
    val starterLogs: List<String> = emptyList(),
    val starterTitle: String = "启动日志",
    val starterDialogVisible: Boolean = false,
    val starterRunning: Boolean = false,
    val authorizedApps: List<ShizukuAppAuth> = emptyList(),
    val statusBanner: String? = null,
    val savedDevices: List<SavedDevice> = emptyList(),
    val discoveredServices: List<DiscoveredAdbService> = emptyList(),
    val activeBackendId: String = "local",
    val activeBackendName: String = "本机 / Shizuku",
    val terminalLines: List<String> = emptyList(),
    val terminalConnected: Boolean = false,
    val commandHistory: List<String> = emptyList(),
    val scripts: List<QuickScript> = emptyList(),
    val apps: List<AppSummary> = emptyList(),
    val appsLoading: Boolean = false,
    val selectedAppDetail: AppDetail? = null,
    val appDetailLoading: Boolean = false,
    val busyMessage: String? = null
)

class MainViewModel(app: Application) : AndroidViewModel(app) {

    private val _state = MutableStateFlow(
        HubUiState(
            debugSnapshot = OemDebugNavigator.readSnapshot(app),
            autoReviveEnabled = HubPrefs.autoReviveEnabled,
            autoDisableWifiAdb = HubPrefs.autoDisableWifiAdbAfterStart,
            autoEnableTcpIp5555 = HubPrefs.autoEnableTcpIp5555,
            themeMode = HubPrefs.themeMode,
            savedDevices = HubPrefs.getSavedDevices(),
            scripts = HubPrefs.builtInScripts + HubPrefs.getCustomScripts()
        )
    )
    val state: StateFlow<HubUiState> = _state.asStateFlow()

    private var mdnsDiscovery: AdbMdns? = null
    private var shellSession: ShellSessionHandle? = null
    private var shellCollectJob: Job? = null
    private val terminalMutex = Mutex()
    private var lastBackendId: String = DeviceManager.activeBackend.value.id
    private var loadAppsJob: Job? = null
    private var appDetailJob: Job? = null

    private val binderListener = Shizuku.OnBinderReceivedListener {
        refreshShizukuStatus()
        viewModelScope.launch(Dispatchers.IO) {
            AutoReviveController.tryGrantWriteSecureSettingsViaShizuku(getApplication())
            refreshShizukuStatus()
        }
    }

    private val binderDeadListener = Shizuku.OnBinderDeadListener {
        refreshShizukuStatus()
    }

    init {
        Shizuku.addBinderReceivedListenerSticky(binderListener)
        Shizuku.addBinderDeadListener(binderDeadListener)
        viewModelScope.launch {
            DeviceManager.activeBackend.collect { backend ->
                val displayName = if (backend.id == "local") "本机 / Shizuku" else backend.name
                val changed = backend.id != lastBackendId
                lastBackendId = backend.id
                _state.update {
                    it.copy(
                        activeBackendId = backend.id,
                        activeBackendName = displayName
                    )
                }
                if (changed) {
                    viewModelScope.launch(Dispatchers.IO) {
                        resetTerminalSession(notice = "[已切换至：$displayName，旧终端会话已断开]")
                    }
                }
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            viewModelScope.launch {
                AdbPairingService.discoveredPairingPort.collect { port ->
                    _state.update { it.copy(discoveredPairingPort = port) }
                }
            }
            viewModelScope.launch {
                AdbPairingService.pairingStatus.collect { status ->
                    _state.update { it.copy(pairingStatus = status) }
                }
            }
        }
        AutoReviveController.registerWifiAutoRevive(app)
        refreshEnvironment()
        probeRoot()
    }

    fun clearBanner() {
        _state.update { it.copy(statusBanner = null) }
    }

    fun showBanner(message: String) {
        _state.update { it.copy(statusBanner = message) }
    }

    fun setThemeMode(mode: ThemeMode) {
        HubPrefs.themeMode = mode
        _state.update { it.copy(themeMode = mode) }
    }

    fun cycleThemeMode() {
        val next = when (_state.value.themeMode) {
            ThemeMode.SYSTEM -> ThemeMode.LIGHT
            ThemeMode.LIGHT -> ThemeMode.DARK
            ThemeMode.DARK -> ThemeMode.SYSTEM
        }
        setThemeMode(next)
    }

    fun refreshEnvironment() {
        refreshNotificationPermission()
        refreshInstalledAppsPermission()
        val ctx = getApplication<Application>()
        _state.update { it.copy(debugSnapshot = OemDebugNavigator.readSnapshot(ctx)) }
        refreshShizukuStatus()
    }

    fun refreshNotificationPermission() {
        val ctx = getApplication<Application>()
        val granted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
        _state.update { it.copy(notificationPermissionGranted = granted) }
    }

    fun refreshInstalledAppsPermission() {
        val ctx = getApplication<Application>()
        val supported = runCatching {
            ctx.packageManager.getPermissionInfo(PERMISSION_GET_INSTALLED_APPS, 0)
            true
        }.getOrDefault(false)
        val granted = if (supported) {
            runCatching {
                ctx.checkSelfPermission(PERMISSION_GET_INSTALLED_APPS) == PackageManager.PERMISSION_GRANTED
            }.getOrDefault(false)
        } else {
            true
        }
        _state.update {
            it.copy(
                supportsRuntimeInstalledAppsPerm = supported,
                installedAppsPermissionGranted = granted
            )
        }
    }

    fun probeRoot() {
        viewModelScope.launch(Dispatchers.IO) {
            val status = AutoReviveController.probeRootStatus()
            _state.update {
                it.copy(
                    rootGranted = status.isRootGranted,
                    rootVersion = status.suVersion,
                    rootDetail = status.detail
                )
            }
        }
    }

    private fun loadShizukuApps(ctx: Context, shizukuRunning: Boolean): List<ShizukuAppAuth> {
        val pm = ctx.packageManager
        return runCatching {
            AuthorizationManager.getPackages(ctx).map { pi ->
                val ai = pi.applicationInfo
                val label = ai?.let { pm.getApplicationLabel(it).toString() } ?: pi.packageName
                val appUid = ai?.uid ?: -1
                ShizukuAppAuth(
                    packageName = pi.packageName,
                    label = label,
                    uid = appUid,
                    granted = shizukuRunning && appUid >= 0 && AuthorizationManager.granted(pi.packageName, appUid)
                )
            }.sortedWith(compareByDescending<ShizukuAppAuth> { it.granted }.thenBy { it.label })
        }.getOrDefault(emptyList())
    }

    fun refreshShizukuStatus() {
        refreshNotificationPermission()
        refreshInstalledAppsPermission()
        val ctx = getApplication<Application>()
        val running = Shizuku.pingBinder()
        val hasWss = AutoReviveController.hasWriteSecureSettings(ctx)
        val snapshot = OemDebugNavigator.readSnapshot(ctx)

        viewModelScope.launch(Dispatchers.IO) {
            val alive5555 = AutoReviveController.isLocalTcpIp5555Listening()
            val authApps = loadShizukuApps(ctx, running)
            if (!running) {
                _state.update {
                    it.copy(
                        shizukuRunning = false,
                        shizukuUid = -1,
                        shizukuApiVersion = -1,
                        shizukuSeLinux = "",
                        tcpIp5555Alive = alive5555,
                        hasWriteSecureSettings = hasWss,
                        debugSnapshot = snapshot,
                        authorizedApps = authApps
                    )
                }
                return@launch
            }
            val uid = runCatching { Shizuku.getUid() }.getOrDefault(-1)
            val apiVer = runCatching { Shizuku.getVersion() }.getOrDefault(-1)
            val selinux = runCatching { Shizuku.getSELinuxContext().orEmpty() }.getOrDefault("")

            _state.update {
                it.copy(
                    shizukuRunning = true,
                    shizukuUid = uid,
                    shizukuApiVersion = apiVer,
                    shizukuSeLinux = selinux,
                    tcpIp5555Alive = alive5555,
                    hasWriteSecureSettings = AutoReviveController.hasWriteSecureSettings(ctx),
                    debugSnapshot = OemDebugNavigator.readSnapshot(ctx),
                    authorizedApps = authApps
                )
            }
        }
    }

    fun openOemDevUnlock(context: Context) {
        val msg = OemDebugNavigator.openAboutPhoneForDevUnlock(context)
        _state.update { it.copy(statusBanner = msg) }
    }

    fun openOemWirelessDebug(context: Context): Boolean {
        val (ok, msg) = OemDebugNavigator.openWirelessDebugging(context)
        _state.update { it.copy(statusBanner = msg) }
        return ok
    }

    fun openDevQuickSettingsTiles(context: Context) {
        val msg = OemDebugNavigator.openDevQuickSettingsTiles(context)
        _state.update { it.copy(statusBanner = msg) }
    }

    fun toggleWirelessDebuggingDirect(enable: Boolean) {
        val appCtx = getApplication<Application>()
        viewModelScope.launch(Dispatchers.IO) {
            val (_, msg) = OemDebugNavigator.toggleWirelessDebuggingDirect(appCtx, enable)
            _state.update {
                it.copy(
                    statusBanner = msg,
                    debugSnapshot = OemDebugNavigator.readSnapshot(appCtx)
                )
            }
        }
    }

    fun disableTcpIp5555() {
        val appCtx = getApplication<Application>()
        viewModelScope.launch(Dispatchers.IO) {
            _state.update { it.copy(busyMessage = "正在关闭网络调试 (tcpip:5555)…") }
            val (_, msg) = AutoReviveController.disableTcpIp5555(appCtx)
            _state.update { it.copy(busyMessage = null, statusBanner = msg) }
            refreshEnvironment()
        }
    }

    fun toggleAppAuth(auth: ShizukuAppAuth, grant: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            if (grant) AuthorizationManager.grant(auth.packageName, auth.uid)
            else AuthorizationManager.revoke(auth.packageName, auth.uid)
            refreshShizukuStatus()
        }
    }

    fun setAutoRevive(enabled: Boolean) {
        HubPrefs.autoReviveEnabled = enabled
        _state.update { it.copy(autoReviveEnabled = enabled) }
    }

    fun setAutoDisableWifiAdb(enabled: Boolean) {
        HubPrefs.autoDisableWifiAdbAfterStart = enabled
        _state.update { it.copy(autoDisableWifiAdb = enabled) }
    }

    fun setAutoEnableTcpIp5555(enabled: Boolean) {
        HubPrefs.autoEnableTcpIp5555 = enabled
        _state.update { it.copy(autoEnableTcpIp5555 = enabled) }
    }

    fun activatePersistentTcpIp5555WithConsole() {
        if (_state.value.starterRunning) return
        _state.update {
            it.copy(
                starterTitle = "持久 5555 离线激活",
                starterDialogVisible = true,
                starterRunning = true,
                starterLogs = listOf("== 虫枢 ADB 离线持久激活 (tcpip:5555) ==")
            )
        }
        viewModelScope.launch(Dispatchers.IO) {
            val (ok, msg) = AutoReviveController.activatePersistentTcpIp5555WithLogs(getApplication()) { line ->
                _state.update { cur -> cur.copy(starterLogs = (cur.starterLogs + line).takeLast(120)) }
            }
            _state.update {
                it.copy(
                    starterRunning = false,
                    statusBanner = msg
                )
            }
            refreshEnvironment()
            if (ok) loadApps()
        }
    }

    fun startViaRootWithConsole() {
        if (_state.value.starterRunning) return
        _state.update {
            it.copy(
                starterTitle = "Root 激活控制台",
                starterDialogVisible = true,
                starterRunning = true,
                starterLogs = listOf("== 虫枢 Root 启动控制台 ==")
            )
        }
        viewModelScope.launch(Dispatchers.IO) {
            val (ok, msg) = AutoReviveController.startRootWithLogs(getApplication()) { line ->
                _state.update { cur -> cur.copy(starterLogs = (cur.starterLogs + line).takeLast(120)) }
            }
            _state.update {
                it.copy(
                    starterRunning = false,
                    statusBanner = msg
                )
            }
            probeRoot()
            refreshShizukuStatus()
            if (ok) loadApps()
        }
    }

    fun stopShizukuViaRoot() {
        viewModelScope.launch(Dispatchers.IO) {
            val (_, msg) = AutoReviveController.stopShizukuViaRoot()
            delay(400)
            _state.update { it.copy(statusBanner = msg) }
            refreshShizukuStatus()
        }
    }

    fun dismissStarterConsole() {
        _state.update { it.copy(starterDialogVisible = false) }
    }

    fun reviveViaWirelessAdb() {
        viewModelScope.launch(Dispatchers.IO) {
            _state.update { it.copy(busyMessage = "正在尝试离线 5555 / 无线调试复活…") }
            val (_, msg) = AutoReviveController.reviveViaWirelessAdb(getApplication())
            _state.update { it.copy(busyMessage = null, statusBanner = msg) }
            refreshShizukuStatus()
        }
    }

    fun pairLocalInApp(port: Int, code: String) {
        viewModelScope.launch(Dispatchers.IO) {
            _state.update { it.copy(busyMessage = "正在与本机端口 $port 配对…") }
            val (ok, pairMsg) = AutoReviveController.pairLocalDirect(getApplication(), port, code)
            if (!ok) {
                _state.update { it.copy(busyMessage = null, statusBanner = "配对失败：$pairMsg") }
                return@launch
            }
            _state.update { it.copy(busyMessage = "配对成功，正在启动 Shizuku 并激活持久 5555…") }
            delay(400)
            val (_, startMsg) = AutoReviveController.reviveViaWirelessAdb(getApplication(), timeoutSec = 10L)
            _state.update { it.copy(busyMessage = null, statusBanner = startMsg) }
            refreshEnvironment()
        }
    }

    fun grantWriteSecureSettingsNow() {
        viewModelScope.launch(Dispatchers.IO) {
            val ok = AutoReviveController.tryGrantWriteSecureSettingsViaShizuku(getApplication())
            _state.update {
                it.copy(
                    hasWriteSecureSettings = ok,
                    statusBanner = if (ok) "已成功授予 WRITE_SECURE_SETTINGS" else "授权失败，请先启动 Shizuku"
                )
            }
        }
    }

    // region Devices
    fun startLanDiscovery() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            _state.update { it.copy(statusBanner = "mDNS 发现需要 Android 11+") }
            return
        }
        stopLanDiscovery()
        _state.update { it.copy(discoveredServices = emptyList()) }
        mdnsDiscovery = AdbMdns(getApplication(), AdbMdns.TLS_CONNECT, localOnly = false) { svc ->
            if (svc == null) return@AdbMdns
            _state.update { state ->
                val list = state.discoveredServices.filterNot { it.host == svc.host && it.port == svc.port } + svc
                state.copy(discoveredServices = list)
            }
        }.also { it.start() }
    }

    fun stopLanDiscovery() {
        mdnsDiscovery?.stop()
        mdnsDiscovery = null
    }

    fun pairAndSaveDevice(name: String, host: String, pairPort: Int, pairCode: String, connectPort: Int?) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            _state.update { it.copy(statusBanner = "无线配对需要 Android 11+") }
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            _state.update { it.copy(busyMessage = "正在配对 $host:$pairPort …") }
            val pairResult = runCatching {
                val key = AdbKey(PreferenceAdbKeyStore(HubPrefs.prefs), "beetlehub")
                AdbPairingClient(host, pairPort, pairCode, key).use { it.start() }
            }
            if (pairResult.getOrDefault(false)) {
                if (connectPort != null && connectPort > 0) {
                    saveAndConnectDevice(name, host, connectPort)
                } else {
                    _state.update { it.copy(busyMessage = null, statusBanner = "配对成功，请填写连接端口添加到设备列表") }
                }
            } else {
                _state.update {
                    it.copy(
                        busyMessage = null,
                        statusBanner = "配对失败: ${pairResult.exceptionOrNull()?.message ?: "配对码错误"}"
                    )
                }
            }
        }
    }

    fun saveAndConnectDevice(name: String, host: String, port: Int) {
        viewModelScope.launch(Dispatchers.IO) {
            val trimmedHost = host.trim()
            val existingList = HubPrefs.getSavedDevices()
            val existing = existingList.firstOrNull { it.host == trimmedHost && it.port == port }
            val device = SavedDevice(
                id = existing?.id ?: UUID.randomUUID().toString().take(8),
                name = name.trim().ifBlank { existing?.name ?: "$trimmedHost:$port" },
                host = trimmedHost,
                port = port
            )
            val updated = existingList.filterNot { it.host == device.host && it.port == device.port } + device
            HubPrefs.saveDevices(updated)
            _state.update { it.copy(savedDevices = updated, busyMessage = "正在连接 ${device.name}…") }
            val res = DeviceManager.connectAndSelectRemote(getApplication(), device)
            _state.update {
                it.copy(
                    busyMessage = null,
                    statusBanner = if (res.isSuccess) "已切换至 ${device.name}" else "连接失败: ${res.exceptionOrNull()?.message}"
                )
            }
            if (res.isSuccess) loadApps()
        }
    }

    fun selectLocalDevice() {
        DeviceManager.selectLocal()
        _state.update { it.copy(statusBanner = "已切回本机 / Shizuku") }
        loadApps()
    }

    fun connectSavedDevice(device: SavedDevice) {
        viewModelScope.launch(Dispatchers.IO) {
            _state.update { it.copy(busyMessage = "正在连接 ${device.name}…") }
            val res = DeviceManager.connectAndSelectRemote(getApplication(), device)
            _state.update {
                it.copy(
                    busyMessage = null,
                    statusBanner = if (res.isSuccess) "已连接 ${device.name}" else "连接失败: ${res.exceptionOrNull()?.message}"
                )
            }
            if (res.isSuccess) loadApps()
        }
    }

    fun deleteSavedDevice(device: SavedDevice) {
        viewModelScope.launch(Dispatchers.IO) {
            DeviceManager.removeRemote(device.id)
            _state.update { it.copy(savedDevices = HubPrefs.getSavedDevices()) }
        }
    }
    // endregion

    // region Terminal & Scripts
    private fun appendTerminalLines(current: List<String>, rawChunk: String): List<String> {
        val normalized = rawChunk.replace("\r\n", "\n").replace("\r", "\n").split('\n')
        val sanitized = normalized
            .filter { it.isNotEmpty() }
            .map { line ->
                if (line.length > MAX_TERMINAL_LINE_CHARS) {
                    line.take(MAX_TERMINAL_LINE_CHARS) + "… [已截断]"
                } else {
                    line
                }
            }
        return if (sanitized.isEmpty()) current else (current + sanitized).takeLast(MAX_TERMINAL_LINES)
    }

    private suspend fun resetTerminalSession(notice: String? = null) {
        val oldSession = terminalMutex.withLock {
            shellCollectJob?.cancel()
            shellCollectJob = null
            val old = shellSession
            shellSession = null
            old
        }
        runCatching { oldSession?.close() }
        _state.update { cur ->
            val nextLines = if (notice != null) {
                (cur.terminalLines + notice).takeLast(MAX_TERMINAL_LINES)
            } else {
                cur.terminalLines
            }
            cur.copy(terminalConnected = false, terminalLines = nextLines)
        }
    }

    private suspend fun ensureTerminalConnectedLocked(): ShellSessionHandle? {
        return terminalMutex.withLock {
            val current = shellSession
            if (current != null && current.isAlive) return@withLock current
            val backend = DeviceManager.activeBackend.value
            try {
                val session = backend.openShell()
                shellCollectJob?.cancel()
                runCatching { current?.close() }
                shellSession = session
                _state.update {
                    it.copy(
                        terminalConnected = true,
                        terminalLines = (it.terminalLines + "[connected: ${backend.name}]").takeLast(MAX_TERMINAL_LINES)
                    )
                }
                shellCollectJob = viewModelScope.launch(Dispatchers.IO) {
                    try {
                        session.output.collect { chunk ->
                            _state.update { cur ->
                                cur.copy(terminalLines = appendTerminalLines(cur.terminalLines, chunk))
                            }
                        }
                        if (shellSession === session) {
                            _state.update {
                                it.copy(
                                    terminalConnected = false,
                                    terminalLines = (it.terminalLines + "[disconnected]").takeLast(MAX_TERMINAL_LINES)
                                )
                            }
                        }
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (t: Throwable) {
                        if (shellSession === session) {
                            _state.update {
                                it.copy(
                                    terminalConnected = false,
                                    terminalLines = (it.terminalLines + "[error: ${t.message}]").takeLast(MAX_TERMINAL_LINES)
                                )
                            }
                        }
                    }
                }
                session
            } catch (ce: CancellationException) {
                throw ce
            } catch (err: Throwable) {
                _state.update {
                    it.copy(
                        terminalConnected = false,
                        terminalLines = (it.terminalLines + "[error: ${err.message}]").takeLast(MAX_TERMINAL_LINES)
                    )
                }
                null
            }
        }
    }

    fun ensureTerminalConnected() {
        viewModelScope.launch(Dispatchers.IO) {
            ensureTerminalConnectedLocked()
        }
    }

    fun sendTerminalCommand(cmd: String) {
        val trimmed = cmd.trim()
        if (trimmed.isEmpty()) return
        _state.update { cur ->
            val history = (listOf(trimmed) + cur.commandHistory.filterNot { it == trimmed }).take(50)
            cur.copy(
                commandHistory = history,
                terminalLines = appendTerminalLines(cur.terminalLines, "$ $trimmed")
            )
        }
        viewModelScope.launch(Dispatchers.IO) {
            val session = ensureTerminalConnectedLocked() ?: return@launch
            session.sendCommand(trimmed)
        }
    }

    fun sendCtrlC() {
        val session = shellSession
        if (session == null || !session.isAlive) {
            _state.update {
                it.copy(terminalLines = (it.terminalLines + "[终端未连接]").takeLast(MAX_TERMINAL_LINES))
            }
            return
        }
        val isLocal = DeviceManager.activeBackend.value.id == "local"
        session.sendCtrlC()
        if (!isLocal) {
            _state.update { it.copy(terminalLines = (it.terminalLines + "^C").takeLast(MAX_TERMINAL_LINES)) }
        }
    }

    fun reconnectTerminal() {
        viewModelScope.launch(Dispatchers.IO) {
            resetTerminalSession()
            ensureTerminalConnectedLocked()
        }
    }

    fun clearTerminal() {
        _state.update { it.copy(terminalLines = emptyList()) }
    }

    fun addCustomScript(title: String, description: String, command: String) {
        val script = QuickScript(
            id = UUID.randomUUID().toString().take(8),
            title = title.trim(),
            description = description.trim(),
            command = command.trim(),
            builtIn = false
        )
        val updated = HubPrefs.getCustomScripts() + script
        HubPrefs.saveCustomScripts(updated)
        _state.update { it.copy(scripts = HubPrefs.builtInScripts + updated) }
    }

    fun deleteCustomScript(id: String) {
        val updated = HubPrefs.getCustomScripts().filterNot { it.id == id }
        HubPrefs.saveCustomScripts(updated)
        _state.update { it.copy(scripts = HubPrefs.builtInScripts + updated) }
    }
    // endregion

    // region App Manager
    private fun enrichLocalApps(ctx: Context, apps: List<AppSummary>): List<AppSummary> {
        val pm = ctx.packageManager
        val pkgMap: Map<String, PackageInfo> = runCatching {
            pm.getInstalledPackages(PackageManager.MATCH_UNINSTALLED_PACKAGES)
        }.recoverCatching {
            pm.getInstalledPackages(0)
        }.getOrDefault(emptyList()).associateBy { it.packageName }

        val collator = Collator.getInstance(Locale.CHINA)
        return apps.map { app ->
            val pi = pkgMap[app.packageName] ?: return@map app
            val ai = pi.applicationInfo
            val realLabel = ai?.let {
                runCatching { pm.getApplicationLabel(it).toString() }.getOrNull()
            }?.takeIf { it.isNotBlank() } ?: app.label
            val verName = app.versionName.ifBlank { pi.versionName.orEmpty() }
            val verCode = if (app.versionCode > 0) {
                app.versionCode
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                pi.longVersionCode
            } else {
                @Suppress("DEPRECATION")
                pi.versionCode.toLong()
            }
            app.copy(
                label = realLabel,
                versionName = verName,
                versionCode = verCode,
                sourceDir = app.sourceDir.ifBlank { ai?.sourceDir.orEmpty() }
            )
        }.sortedWith { a, b ->
            val cmp = collator.compare(a.label, b.label)
            if (cmp != 0) cmp else a.packageName.compareTo(b.packageName)
        }
    }

    private fun enrichLocalAppSummary(ctx: Context, summary: AppSummary): AppSummary {
        val pm = ctx.packageManager
        val pi = runCatching {
            pm.getPackageInfo(summary.packageName, PackageManager.MATCH_UNINSTALLED_PACKAGES)
        }.recoverCatching {
            pm.getPackageInfo(summary.packageName, 0)
        }.getOrNull() ?: return summary
        val realLabel = pi.applicationInfo?.let {
            runCatching { pm.getApplicationLabel(it).toString() }.getOrNull()
        }?.takeIf { it.isNotBlank() } ?: summary.label
        val verName = summary.versionName.ifBlank { pi.versionName.orEmpty() }
        val verCode = if (summary.versionCode > 0) {
            summary.versionCode
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            pi.longVersionCode
        } else {
            @Suppress("DEPRECATION")
            pi.versionCode.toLong()
        }
        return summary.copy(
            label = realLabel,
            versionName = verName,
            versionCode = verCode,
            sourceDir = summary.sourceDir.ifBlank { pi.applicationInfo?.sourceDir.orEmpty() }
        )
    }

    fun loadApps(includeSystem: Boolean = true) {
        loadAppsJob?.cancel()
        loadAppsJob = viewModelScope.launch(Dispatchers.IO) {
            _state.update { it.copy(appsLoading = true) }
            val backend = DeviceManager.activeBackend.value
            val targetBackendId = backend.id
            try {
                val rawList = backend.privilegedOps()
                    .listApps(includeSystem = includeSystem)
                    .distinctBy { it.packageName }
                val finalList = if (targetBackendId == "local") {
                    enrichLocalApps(getApplication(), rawList)
                } else {
                    rawList
                }
                if (DeviceManager.activeBackend.value.id == targetBackendId) {
                    _state.update { it.copy(apps = finalList, appsLoading = false) }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Throwable) {
                if (DeviceManager.activeBackend.value.id == targetBackendId) {
                    _state.update { st ->
                        st.copy(
                            apps = emptyList(),
                            appsLoading = false,
                            statusBanner = "加载应用失败: ${e.message}"
                        )
                    }
                }
            }
        }
    }

    fun openAppDetail(packageName: String) {
        appDetailJob?.cancel()
        appDetailJob = viewModelScope.launch(Dispatchers.IO) {
            _state.update { it.copy(appDetailLoading = true) }
            val backend = DeviceManager.activeBackend.value
            val targetBackendId = backend.id
            try {
                val rawDetail = backend.privilegedOps().getAppDetail(packageName)
                val deduped = rawDetail?.copy(
                    components = rawDetail.components.distinctBy { "${it.kind}:${it.name}" },
                    appOps = rawDetail.appOps.distinctBy { it.opName }
                )
                val detail = if (deduped != null && targetBackendId == "local") {
                    deduped.copy(summary = enrichLocalAppSummary(getApplication(), deduped.summary))
                } else {
                    deduped
                }
                if (DeviceManager.activeBackend.value.id == targetBackendId) {
                    _state.update { it.copy(selectedAppDetail = detail, appDetailLoading = false) }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Throwable) {
                if (DeviceManager.activeBackend.value.id == targetBackendId) {
                    _state.update {
                        it.copy(
                            selectedAppDetail = null,
                            appDetailLoading = false,
                            statusBanner = "读取应用详情失败: ${e.message}"
                        )
                    }
                }
            }
        }
    }

    fun dismissAppDetail() {
        _state.update { it.copy(selectedAppDetail = null) }
    }

    fun setAppEnabled(packageName: String, enabled: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            val res = DeviceManager.activeBackend.value.privilegedOps().setAppEnabled(packageName, enabled)
            _state.update { it.copy(statusBanner = res.message.ifBlank { if (res.success) "操作成功" else "操作失败" }) }
            loadApps()
            if (_state.value.selectedAppDetail?.summary?.packageName == packageName) {
                openAppDetail(packageName)
            }
        }
    }

    fun batchSetEnabled(packages: Set<String>, enabled: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            val ops = DeviceManager.activeBackend.value.privilegedOps()
            var okCount = 0
            packages.forEach { pkg ->
                if (ops.setAppEnabled(pkg, enabled).success) okCount++
            }
            _state.update { it.copy(statusBanner = "批量完成：$okCount/${packages.size} 成功") }
            loadApps()
        }
    }

    fun batchUninstall(packages: Set<String>) {
        viewModelScope.launch(Dispatchers.IO) {
            val ops = DeviceManager.activeBackend.value.privilegedOps()
            var okCount = 0
            packages.forEach { pkg ->
                if (ops.uninstall(pkg, keepData = false, userId = 0).success) okCount++
            }
            _state.update { it.copy(statusBanner = "批量卸载：$okCount/${packages.size} 成功") }
            loadApps()
        }
    }

    fun uninstallApp(packageName: String, keepData: Boolean = false) {
        viewModelScope.launch(Dispatchers.IO) {
            val res = DeviceManager.activeBackend.value.privilegedOps().uninstall(packageName, keepData, 0)
            _state.update { it.copy(statusBanner = res.message.ifBlank { if (res.success) "已卸载" else "卸载失败" }, selectedAppDetail = null) }
            loadApps()
        }
    }

    fun forceStopApp(packageName: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val res = DeviceManager.activeBackend.value.privilegedOps().forceStop(packageName)
            _state.update { it.copy(statusBanner = res.message.ifBlank { "已强停" }) }
        }
    }

    fun clearAppData(packageName: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val res = DeviceManager.activeBackend.value.privilegedOps().clearData(packageName)
            _state.update { it.copy(statusBanner = res.message.ifBlank { if (res.success) "已清除数据" else "清除失败" }) }
        }
    }

    fun extractApk(app: AppSummary) {
        viewModelScope.launch(Dispatchers.IO) {
            if (app.sourceDir.isBlank()) {
                _state.update { it.copy(statusBanner = "提取失败：未获取到 ${app.packageName} 的安装包路径") }
                return@launch
            }
            val safeName = app.packageName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
            val target = "/sdcard/Download/${safeName}_${app.versionCode}.apk"
            val qSrc = ShellFallbackPrivilegedOps.shellQuote(app.sourceDir)
            val qDst = ShellFallbackPrivilegedOps.shellQuote(target)
            val out = DeviceManager.activeBackend.value.exec("cp $qSrc $qDst && ls -lh $qDst")
            _state.update { it.copy(statusBanner = "提取结果: ${out.trim().take(120)}") }
        }
    }

    fun toggleComponent(packageName: String, componentName: String, enabled: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            val res = DeviceManager.activeBackend.value.privilegedOps().setComponentEnabled(packageName, componentName, enabled)
            _state.update { it.copy(statusBanner = res.message.ifBlank { if (res.success) "组件状态已更新" else "操作失败" }) }
            openAppDetail(packageName)
        }
    }

    fun setAppOpMode(packageName: String, uid: Int, opName: String, mode: AppOpMode) {
        viewModelScope.launch(Dispatchers.IO) {
            val res = DeviceManager.activeBackend.value.privilegedOps().setAppOpMode(packageName, uid, opName, mode)
            _state.update { it.copy(statusBanner = res.message.ifBlank { "已设置 $opName -> ${mode.label}" }) }
            openAppDetail(packageName)
        }
    }

    fun installApkFromUri(uri: Uri, providedDisplayName: String? = null) {
        val appCtx = getApplication<Application>()
        viewModelScope.launch(Dispatchers.IO) {
            val displayName = providedDisplayName ?: runCatching {
                var resolved = "package.apk"
                appCtx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                    val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0 && c.moveToFirst()) resolved = c.getString(idx) ?: resolved
                }
                resolved
            }.getOrDefault("package.apk")
            _state.update { it.copy(busyMessage = "正在准备安装包 $displayName…") }
            val backend: DeviceBackend = DeviceManager.activeBackend.value
            val stagedPaths = mutableListOf<String>()
            val workDir = File(appCtx.cacheDir, "apk_stage_${System.currentTimeMillis()}").apply { mkdirs() }
            try {
                val isBundle = displayName.endsWith(".apks", true) ||
                    displayName.endsWith(".xapk", true) ||
                    displayName.endsWith(".apkm", true) ||
                    displayName.endsWith(".zip", true)
                val localApks = mutableListOf<File>()
                if (isBundle) {
                    appCtx.contentResolver.openInputStream(uri)?.use { input ->
                        ZipInputStream(input).use { zis ->
                            var entryIdx = 0
                            while (true) {
                                val entry = zis.nextEntry ?: break
                                if (!entry.isDirectory && entry.name.endsWith(".apk", true)) {
                                    val baseName = File(entry.name).name.replace(Regex("[^a-zA-Z0-9._-]"), "_")
                                    val outFile = File(workDir, "${entryIdx++}_$baseName")
                                    outFile.outputStream().use { out -> zis.copyTo(out) }
                                    localApks += outFile
                                }
                            }
                        }
                    }
                } else {
                    val outFile = File(workDir, "base.apk")
                    appCtx.contentResolver.openInputStream(uri)?.use { input ->
                        outFile.outputStream().use { out -> input.copyTo(out) }
                    }
                    localApks += outFile
                }

                if (localApks.isEmpty()) {
                    _state.update { it.copy(busyMessage = null, statusBanner = "压缩包内未找到 APK 文件") }
                    return@launch
                }

                localApks.forEachIndexed { idx, file ->
                    val remotePath = "/data/local/tmp/shub_install_${System.currentTimeMillis()}_$idx.apk"
                    val ok = backend.pushFile(remotePath, file)
                    if (!ok) error("推送安装包失败: ${file.name}")
                    stagedPaths += remotePath
                }

                _state.update { it.copy(busyMessage = "正在安装 ${stagedPaths.size} 个 APK 分包…") }
                val res = backend.privilegedOps().installApks(ApkInstallRequest(stagedPaths))
                _state.update {
                    it.copy(
                        busyMessage = null,
                        statusBanner = if (res.success) "安装成功" else "安装失败: ${res.message}"
                    )
                }
                if (res.success) loadApps()
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Throwable) {
                _state.update { it.copy(busyMessage = null, statusBanner = "安装异常: ${e.message}") }
            } finally {
                withContext(NonCancellable) {
                    if (stagedPaths.isNotEmpty() && backend.isConnected) {
                        runCatching {
                            backend.exec("rm -f ${stagedPaths.joinToString(" ") { ShellFallbackPrivilegedOps.shellQuote(it) }}")
                        }
                    }
                    runCatching { workDir.deleteRecursively() }
                }
            }
        }
    }
    // endregion

    override fun onCleared() {
        stopLanDiscovery()
        loadAppsJob?.cancel()
        appDetailJob?.cancel()
        shellCollectJob?.cancel()
        val oldSession = shellSession
        shellSession = null
        Shizuku.removeBinderReceivedListener(binderListener)
        Shizuku.removeBinderDeadListener(binderDeadListener)
        CoroutineScope(Dispatchers.IO).launch {
            runCatching { oldSession?.close() }
            runCatching { DeviceManager.disconnectAll() }
        }
        super.onCleared()
    }

    companion object {
        const val PERMISSION_GET_INSTALLED_APPS = "com.android.permission.GET_INSTALLED_APPS"
        private const val MAX_TERMINAL_LINES = 600
        private const val MAX_TERMINAL_LINE_CHARS = 4096
    }
}
