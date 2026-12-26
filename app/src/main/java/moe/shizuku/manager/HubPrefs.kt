package moe.shizuku.manager

import android.content.Context
import android.content.SharedPreferences
import android.os.UserManager
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken

data class SavedDevice(
    val id: String,
    val name: String,
    val host: String,
    val port: Int,
    val kind: String = "WIFI" // WIFI | USB_OTG
)

data class QuickScript(
    val id: String,
    val title: String,
    val description: String,
    val command: String,
    val builtIn: Boolean = false
)

enum class LaunchMethod {
    UNKNOWN,
    ROOT,
    ADB
}

enum class ThemeMode(val label: String) {
    SYSTEM("跟随系统"),
    LIGHT("浅色"),
    DARK("深色")
}

object HubPrefs {
    private const val PREF_NAME = "shizuku_adb_hub"
    private const val CE_PREF_NAME = "shizuku_adb_hub_ce"
    private const val KEY_AUTO_REVIVE = "auto_revive"
    private const val KEY_AUTO_DISABLE_WIFI_ADB = "auto_disable_wifi_adb"
    private const val KEY_AUTO_ENABLE_TCPIP_5555 = "auto_enable_tcpip_5555"
    private const val KEY_PERSISTENT_TCPIP_ACTIVATED = "persistent_tcpip_activated"
    private const val KEY_LAST_LAUNCH = "last_launch_method"
    private const val KEY_THEME_MODE = "theme_mode"
    private const val KEY_SAVED_DEVICES = "saved_devices"
    private const val KEY_CUSTOM_SCRIPTS = "custom_scripts"
    private const val KEY_CE_MIGRATED = "ce_data_migrated_v1"

    private val gson = Gson()
    lateinit var prefs: SharedPreferences
        private set

    @Volatile
    private var cePrefs: SharedPreferences? = null

    @Volatile
    private var appContext: Context? = null

    fun init(context: Context) {
        val app = context.applicationContext ?: context
        appContext = app
        // DE 存储仅承载 Direct Boot 引导所需开关、主题与 AndroidKeyStore 加密后的 adbkey 密文
        val deCtx = app.createDeviceProtectedStorageContext()
        val um = app.getSystemService(UserManager::class.java)
        val unlocked = um?.isUserUnlocked != false
        if (unlocked) {
            runCatching { deCtx.moveSharedPreferencesFrom(app, PREF_NAME) }
        }
        prefs = deCtx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        if (unlocked) {
            ensureCePrefs(app)
        }
    }

    private fun ensureCePrefs(context: Context? = appContext): SharedPreferences? {
        cePrefs?.let { return it }
        val ctx = context ?: return null
        val um = ctx.getSystemService(UserManager::class.java)
        if (um?.isUserUnlocked == false) return null
        val ce = runCatching {
            ctx.getSharedPreferences(CE_PREF_NAME, Context.MODE_PRIVATE)
        }.getOrNull() ?: return null
        if (!prefs.getBoolean(KEY_CE_MIGRATED, false)) {
            val savedDevices = prefs.getString(KEY_SAVED_DEVICES, null)
            val customScripts = prefs.getString(KEY_CUSTOM_SCRIPTS, null)
            val ceEditor = ce.edit()
            if (savedDevices != null && !ce.contains(KEY_SAVED_DEVICES)) {
                ceEditor.putString(KEY_SAVED_DEVICES, savedDevices)
            }
            if (customScripts != null && !ce.contains(KEY_CUSTOM_SCRIPTS)) {
                ceEditor.putString(KEY_CUSTOM_SCRIPTS, customScripts)
            }
            if (ceEditor.commit()) {
                prefs.edit()
                    .remove(KEY_SAVED_DEVICES)
                    .remove(KEY_CUSTOM_SCRIPTS)
                    .putBoolean(KEY_CE_MIGRATED, true)
                    .apply()
            }
        }
        cePrefs = ce
        return ce
    }

    var autoReviveEnabled: Boolean
        get() = prefs.getBoolean(KEY_AUTO_REVIVE, true)
        set(value) = prefs.edit().putBoolean(KEY_AUTO_REVIVE, value).apply()

    var autoDisableWifiAdbAfterStart: Boolean
        get() = prefs.getBoolean(KEY_AUTO_DISABLE_WIFI_ADB, true)
        set(value) = prefs.edit().putBoolean(KEY_AUTO_DISABLE_WIFI_ADB, value).apply()

    /**
     * 注意：adbd 执行 `tcpip:5555` 后实际监听 `0.0.0.0:5555`（局域网可达），并非仅限回环 `127.0.0.1`。
     * 默认关闭，仅在用户知情并主动开启时启用。
     */
    var autoEnableTcpIp5555: Boolean
        get() = prefs.getBoolean(KEY_AUTO_ENABLE_TCPIP_5555, false)
        set(value) = prefs.edit().putBoolean(KEY_AUTO_ENABLE_TCPIP_5555, value).apply()

    var persistentTcpIpActivated: Boolean
        get() = prefs.getBoolean(KEY_PERSISTENT_TCPIP_ACTIVATED, false)
        set(value) = prefs.edit().putBoolean(KEY_PERSISTENT_TCPIP_ACTIVATED, value).apply()

    var lastLaunchMethod: LaunchMethod
        get() = runCatching {
            LaunchMethod.valueOf(prefs.getString(KEY_LAST_LAUNCH, LaunchMethod.UNKNOWN.name)!!)
        }.getOrDefault(LaunchMethod.UNKNOWN)
        set(value) = prefs.edit().putString(KEY_LAST_LAUNCH, value.name).apply()

    var themeMode: ThemeMode
        get() = runCatching {
            ThemeMode.valueOf(prefs.getString(KEY_THEME_MODE, ThemeMode.SYSTEM.name)!!)
        }.getOrDefault(ThemeMode.SYSTEM)
        set(value) = prefs.edit().putString(KEY_THEME_MODE, value.name).apply()

    fun getSavedDevices(): List<SavedDevice> {
        val store = ensureCePrefs() ?: return emptyList()
        val raw = store.getString(KEY_SAVED_DEVICES, null) ?: return emptyList()
        return runCatching {
            val type = object : TypeToken<List<SavedDevice>>() {}.type
            gson.fromJson<List<SavedDevice>>(raw, type) ?: emptyList()
        }.getOrDefault(emptyList())
    }

    fun saveDevices(devices: List<SavedDevice>) {
        val store = ensureCePrefs() ?: return
        store.edit().putString(KEY_SAVED_DEVICES, gson.toJson(devices)).apply()
    }

    fun getCustomScripts(): List<QuickScript> {
        val store = ensureCePrefs() ?: return emptyList()
        val raw = store.getString(KEY_CUSTOM_SCRIPTS, null) ?: return emptyList()
        return runCatching {
            val type = object : TypeToken<List<QuickScript>>() {}.type
            gson.fromJson<List<QuickScript>>(raw, type) ?: emptyList()
        }.getOrDefault(emptyList())
    }

    fun saveCustomScripts(scripts: List<QuickScript>) {
        val store = ensureCePrefs() ?: return
        store.edit().putString(KEY_CUSTOM_SCRIPTS, gson.toJson(scripts)).apply()
    }

    val builtInScripts: List<QuickScript> = listOf(
        QuickScript(
            id = "builtin_start_shizuku",
            title = "帮远端设备激活 Shizuku",
            description = "在「设备」页切到其他设备后，一键拉起对方设备上的 Shizuku 服务",
            command = "sh -c 'P=\$(pm path moe.shizuku.privileged.api | head -n1 | cut -d: -f2); D=\$(dirname \"\$P\"); find \"\$D/lib\" -name libshizuku.so | head -n1 | xargs -r sh -c \"exec \\\"\\\$0\\\"\"'",
            builtIn = true
        ),
        QuickScript(
            id = "builtin_anim_05",
            title = "动画倍率设为 0.5x",
            description = "加快窗口/过渡/动画师缩放，提升界面跟手度",
            command = "settings put global window_animation_scale 0.5 && settings put global transition_animation_scale 0.5 && settings put global animator_duration_scale 0.5",
            builtIn = true
        ),
        QuickScript(
            id = "builtin_anim_10",
            title = "动画倍率恢复 1.0x",
            description = "恢复系统默认动画时长倍率",
            command = "settings put global window_animation_scale 1.0 && settings put global transition_animation_scale 1.0 && settings put global animator_duration_scale 1.0",
            builtIn = true
        ),
        QuickScript(
            id = "builtin_wm_info",
            title = "查看屏幕分辨率与 DPI",
            description = "查看物理与覆盖分辨率、屏幕密度",
            command = "wm size && wm density",
            builtIn = true
        ),
        QuickScript(
            id = "builtin_device_info",
            title = "查看机型与系统信息",
            description = "输出型号、品牌、Android 版本/API、架构与内核版本",
            command = "echo \"型号: \$(getprop ro.product.brand) \$(getprop ro.product.model)\" && echo \"系统: Android \$(getprop ro.build.version.release) (SDK \$(getprop ro.build.version.sdk))\" && echo \"架构: \$(getprop ro.product.cpu.abi)\" && echo \"内核: \$(uname -r)\"",
            builtIn = true
        ),
        QuickScript(
            id = "builtin_wifi_ip",
            title = "查看本机局域网 IP",
            description = "查看当前 Wi-Fi / 网卡的 IPv4 地址",
            command = "ip -4 addr show wlan0 2>/dev/null || ip -4 addr show | grep \"inet \"",
            builtIn = true
        ),
        QuickScript(
            id = "builtin_battery",
            title = "查看电池与充电状态",
            description = "显示电量、温度、电压、充电方式与健康状态",
            command = "dumpsys battery",
            builtIn = true
        ),
        QuickScript(
            id = "builtin_mem_storage",
            title = "查看内存与存储空间",
            description = "查看运行内存与 /data、内部存储剩余容量",
            command = "free -h && echo \"---\" && df -h /data /storage/emulated",
            builtIn = true
        ),
        QuickScript(
            id = "builtin_top_activity",
            title = "查看当前前台页面",
            description = "获取正在前台显示的包名与 Activity 名称",
            command = "dumpsys activity activities | grep -E \"topResumedActivity|mResumedActivity|ResumedActivity\" | head -n 5",
            builtIn = true
        ),
        QuickScript(
            id = "builtin_trim_cache",
            title = "清理全机应用缓存",
            description = "安全释放系统可回收缓存，不删除任何应用数据",
            command = "pm trim-caches 999999999999 && echo \"系统可回收缓存已清理\"",
            builtIn = true
        ),
        QuickScript(
            id = "builtin_reset_wm",
            title = "恢复默认分辨率与 DPI",
            description = "重置自定义分辨率和显示密度，恢复出厂默认值",
            command = "wm size reset && wm density reset && wm size && wm density",
            builtIn = true
        ),
        QuickScript(
            id = "builtin_stayon_on",
            title = "开启充电时屏幕常亮",
            description = "插电调试时保持屏幕常亮不自动熄屏",
            command = "svc power stayon true && echo \"已开启充电常亮\"",
            builtIn = true
        ),
        QuickScript(
            id = "builtin_stayon_off",
            title = "关闭充电时屏幕常亮",
            description = "恢复充电时按系统超时正常熄屏",
            command = "svc power stayon false && echo \"已关闭充电常亮\"",
            builtIn = true
        ),
        QuickScript(
            id = "builtin_top_cpu",
            title = "查看高占用进程",
            description = "抓取一帧 CPU 占用最高的 15 个进程快照",
            command = "top -n 1 -b -m 15 2>/dev/null || ps -A | head -n 25",
            builtIn = true
        ),
        QuickScript(
            id = "builtin_crash_log",
            title = "查看最近应用崩溃日志",
            description = "读取系统 crash 缓冲区最近 60 行记录用于排查闪退",
            command = "logcat -d -b crash -t 60",
            builtIn = true
        )
    )
}
