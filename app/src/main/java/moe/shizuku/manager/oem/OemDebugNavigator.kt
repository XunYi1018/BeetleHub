package moe.shizuku.manager.oem

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.core.os.bundleOf
import com.topjohnwu.superuser.Shell
import moe.shizuku.manager.revive.AutoReviveController

enum class OemFamily {
    XIAOMI,
    OPPO_COLOROS,
    VIVO_ORIGINOS,
    HUAWEI_HONOR,
    SAMSUNG,
    AOSP_GENERIC
}

data class OemGuide(
    val family: OemFamily,
    val brandDisplay: String,
    val devUnlockPath: String,
    val devTapTarget: String,
    val wirelessDebugPath: String,
    val oemTips: List<String>
)

data class DebugSetupSnapshot(
    val devOptionsEnabled: Boolean,
    val usbDebugEnabled: Boolean,
    val wirelessDebugEnabled: Boolean,
    val oemGuide: OemGuide,
    val manufacturer: String,
    val model: String,
    val androidVersion: String
)

/**
 * 全厂商隐藏开发者选项与无线调试智能适配器：
 * 1. 自动检测开发者选项、USB 调试、无线调试实时状态（无需特殊权限）。
 * 2. 针对 vivo (OriginOS) / OPPO (ColorOS) / 华为 (HarmonyOS) 规避会白屏/被拦截的 SubSettings 注入，
 *    直接使用公开白名单 ACTION_APPLICATION_DEVELOPMENT_SETTINGS + fragment_args_key 高亮滚动定位。
 * 3. 支持直达「快捷设置开发者图块」固定系统「无线调试」磁贴，以及在具备 WRITE_SECURE_SETTINGS / Root 时一键直切无线调试开关。
 */
object OemDebugNavigator {

    fun detectOemFamily(): OemFamily {
        val m = Build.MANUFACTURER.lowercase()
        val b = Build.BRAND.lowercase()
        return when {
            m.contains("xiaomi") || b.contains("redmi") || b.contains("poco") -> OemFamily.XIAOMI
            m.contains("oppo") || m.contains("oneplus") || m.contains("realme") ||
                b.contains("oneplus") || b.contains("realme") -> OemFamily.OPPO_COLOROS
            m.contains("vivo") || b.contains("iqoo") -> OemFamily.VIVO_ORIGINOS
            m.contains("huawei") || m.contains("honor") -> OemFamily.HUAWEI_HONOR
            m.contains("samsung") -> OemFamily.SAMSUNG
            else -> OemFamily.AOSP_GENERIC
        }
    }

    fun getGuide(family: OemFamily = detectOemFamily()): OemGuide = when (family) {
        OemFamily.XIAOMI -> OemGuide(
            family = family,
            brandDisplay = "小米 / HyperOS",
            devUnlockPath = "设置 → 我的设备 → 全部参数与信息 → 连续点击「OS 版本」7 次",
            devTapTarget = "OS 版本 / MIUI 版本",
            wirelessDebugPath = "设置 → 更多设置 → 开发者选项 → 无线调试",
            oemTips = listOf(
                "联网并登录小米账号（部分机型需插卡），在开发者选项开启「USB 调试」与「USB 调试（安全设置）」。",
                "将虫枢省电策略设为「无限制」并在多任务加锁，防止 HyperOS 杀后台导致服务掉线。",
                "先在上方放行「通知栏」与「读取应用列表」权限；点「开发者磁贴」可固定控制中心无线调试开关。"
            )
        )
        OemFamily.OPPO_COLOROS -> OemGuide(
            family = family,
            brandDisplay = "OPPO / 一加 / 真我",
            devUnlockPath = "设置 → 关于本机（或关于手机）→ 版本信息 → 连续点击「版本号」7 次",
            devTapTarget = "版本号",
            wirelessDebugPath = "设置 → 系统设置（或其它设置）→ 开发者选项 → 无线调试",
            oemTips = listOf(
                "ColorOS 14/15 请在开发者选项底部开启「禁止权限监控」；ColorOS 16 中文界面隐藏了该项，可临时把系统语言切为英文，开启 Disable system optimization / Disable permission monitoring 后再切回中文（设置会保留）。",
                "必须连接 Wi-Fi 后再点进「无线调试」文字进入二级页选择配对码配对；若通知栏无输入框，可直接在首页点「输码」分屏输入。",
                "点「开发者磁贴」可将系统「无线调试」固定到控制中心，长按直达配对页。"
            )
        )
        OemFamily.VIVO_ORIGINOS -> OemGuide(
            family = family,
            brandDisplay = "vivo / iQOO",
            devUnlockPath = "设置 → 系统管理 → 关于手机 → 版本信息 → 连续点击「软件版本号」7 次",
            devTapTarget = "软件版本号",
            wirelessDebugPath = "设置 → 系统管理 → 开发者选项 → 无线调试",
            oemTips = listOf(
                "请先连接 Wi-Fi，在开发者选项同时开启「USB 调试」与「无线调试」，并点击「无线调试」文字本身进入二级页使用配对码配对（不要只拨右侧开关）。",
                "OriginOS 默认折叠通知并限制后台，请允许虫枢「自启动」与「通知显示不折叠」。",
                "点「开发者磁贴」可添加系统「无线调试」控制中心开关，下拉一键启停。"
            )
        )
        OemFamily.HUAWEI_HONOR -> OemGuide(
            family = family,
            brandDisplay = "华为 / 荣耀",
            devUnlockPath = "设置 → 关于手机 → 连续点击「版本号」7 次（需输入锁屏密码）",
            devTapTarget = "版本号",
            wirelessDebugPath = "设置 → 系统和更新 → 开发人员选项 → 无线调试",
            oemTips = listOf(
                "开启「仅充电模式下允许 ADB 调试」可提升稳定性。",
                "建议激活「持久 5555」，断网状态下本机 ADB 与 Shizuku 仍保持可用。"
            )
        )
        OemFamily.SAMSUNG -> OemGuide(
            family = family,
            brandDisplay = "三星 / One UI",
            devUnlockPath = "设置 → 关于手机 → 软件信息 → 连续点击「编译编号」7 次",
            devTapTarget = "编译编号",
            wirelessDebugPath = "设置 → 开发者选项 → 无线调试",
            oemTips = listOf(
                "开启「自动拦截程序」会禁用 USB/无线调试，请先在安全与隐私中关闭。"
            )
        )
        OemFamily.AOSP_GENERIC -> OemGuide(
            family = family,
            brandDisplay = "原生 Android",
            devUnlockPath = "设置 → 关于手机 → 连续点击「版本号」7 次",
            devTapTarget = "版本号",
            wirelessDebugPath = "设置 → 系统 → 开发者选项 → 无线调试",
            oemTips = listOf(
                "建议首次配对后开启「持久 5555」，重启前断网依旧可用。"
            )
        )
    }

    fun readSnapshot(context: Context): DebugSetupSnapshot {
        val cr = context.contentResolver
        val devEnabled = runCatching {
            Settings.Global.getInt(cr, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0) == 1
        }.getOrDefault(false)
        val usbEnabled = runCatching {
            Settings.Global.getInt(cr, Settings.Global.ADB_ENABLED, 0) == 1
        }.getOrDefault(false)
        val wifiEnabled = runCatching {
            Settings.Global.getInt(cr, "adb_wifi_enabled", 0) == 1
        }.getOrDefault(false)

        return DebugSetupSnapshot(
            devOptionsEnabled = devEnabled,
            usbDebugEnabled = usbEnabled,
            wirelessDebugEnabled = wifiEnabled,
            oemGuide = getGuide(),
            manufacturer = Build.MANUFACTURER.replaceFirstChar { it.uppercase() },
            model = Build.MODEL,
            androidVersion = Build.VERSION.RELEASE
        )
    }

    fun openAboutPhoneForDevUnlock(context: Context): String {
        val guide = getGuide()
        val candidates = buildList {
            if (guide.family == OemFamily.XIAOMI) {
                add(
                    Intent().setComponent(
                        ComponentName(
                            "com.android.settings",
                            "com.android.settings.Settings\$MyDeviceInfoActivity"
                        )
                    )
                )
            }
            add(Intent(Settings.ACTION_DEVICE_INFO_SETTINGS))
            add(Intent(Settings.ACTION_SETTINGS))
        }
        for (intent in candidates) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (runCatching { context.startActivity(intent) }.isSuccess) {
                return "请连续点击「${guide.devTapTarget}」7 次开启开发者选项"
            }
        }
        return "请手动前往：${guide.devUnlockPath}"
    }

    /**
     * 按厂商白名单安全直达无线调试：
     * - vivo / OPPO / 华为 跳过 SubSettings 注入（避免白屏/报错），直走公开 ACTION_APPLICATION_DEVELOPMENT_SETTINGS + 高亮定位；
     * - 小米 / 三星 / 原生 AOSP 优先尝试 SubSettings 直达二级页，失败自动降级。
     */
    fun openWirelessDebugging(context: Context): Pair<Boolean, String> {
        val snapshot = readSnapshot(context)
        val guide = snapshot.oemGuide
        if (!snapshot.devOptionsEnabled) {
            val tip = openAboutPhoneForDevUnlock(context)
            return false to "开发者选项默认隐藏：$tip"
        }

        val highlightDevIntent = Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS).apply {
            putExtra(":settings:fragment_args_key", "toggle_adb_wireless")
            putExtra(
                ":settings:show_fragment_args",
                bundleOf(":settings:fragment_args_key" to "toggle_adb_wireless")
            )
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val plainDevIntent = Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val subSettingsIntent = Intent().apply {
            component = ComponentName("com.android.settings", "com.android.settings.SubSettings")
            putExtra(":settings:show_fragment", "com.android.settings.development.WirelessDebuggingFragment")
            putExtra(":settings:show_fragment_title", "无线调试")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

        val skipSubSettings = guide.family == OemFamily.VIVO_ORIGINOS ||
            guide.family == OemFamily.OPPO_COLOROS ||
            guide.family == OemFamily.HUAWEI_HONOR

        val candidates = if (skipSubSettings) {
            listOf(
                highlightDevIntent to "已定位「无线调试」，请开启开关并点击「使用配对码配对设备」",
                plainDevIntent to "已打开开发者选项：${guide.wirelessDebugPath}"
            )
        } else {
            listOf(
                subSettingsIntent to "已直达无线调试页面",
                highlightDevIntent to "已定位「无线调试」，请开启开关并点击「使用配对码配对设备」",
                plainDevIntent to "已打开开发者选项：${guide.wirelessDebugPath}"
            )
        }

        for ((intent, msg) in candidates) {
            if (runCatching { context.startActivity(intent) }.isSuccess) {
                return true to msg
            }
        }
        return false to "无法自动跳转系统设置，请手动前往：${guide.wirelessDebugPath}"
    }

    /**
     * 定位「快捷设置开发者图块」页面，方便用户在控制中心固定系统自带的「无线调试」磁贴
     * （点击一键开关无线调试，长按直达无线调试二级页，vivo/OPPO/小米均适用）。
     */
    fun openDevQuickSettingsTiles(context: Context): String {
        val snapshot = readSnapshot(context)
        if (!snapshot.devOptionsEnabled) {
            val tip = openAboutPhoneForDevUnlock(context)
            return "请先开启开发者选项：$tip"
        }
        val highlight = Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS).apply {
            putExtra(":settings:fragment_args_key", "quick_settings_tiles")
            putExtra(
                ":settings:show_fragment_args",
                bundleOf(":settings:fragment_args_key" to "quick_settings_tiles")
            )
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val fallback = Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return if (runCatching { context.startActivity(highlight) }.isSuccess ||
            runCatching { context.startActivity(fallback) }.isSuccess
        ) {
            "请在「快捷设置开发者图块」中开启「无线调试」，之后即可在下拉控制中心一键开关"
        } else {
            "无法打开开发者选项，请手动前往：${snapshot.oemGuide.wirelessDebugPath}"
        }
    }

    /**
     * 一键直接开关本机无线调试（无需进系统设置）：
     * 1. 优先 WRITE_SECURE_SETTINGS（免 Root）；
     * 2. 其次 Root；
     * 3. 都未授权时自动降级为打开对应厂商的无线调试设置页。
     */
    fun toggleWirelessDebuggingDirect(context: Context, enable: Boolean): Pair<Boolean, String> {
        val targetVal = if (enable) 1 else 0
        if (AutoReviveController.hasWriteSecureSettings(context)) {
            return runCatching {
                val cr = context.contentResolver
                if (enable) {
                    Settings.Global.putInt(cr, Settings.Global.ADB_ENABLED, 1)
                }
                Settings.Global.putInt(cr, "adb_wifi_enabled", targetVal)
                true to if (enable) "已直接开启无线调试" else "已直接关闭无线调试"
            }.getOrElse {
                openWirelessDebugging(context)
            }
        }
        val root = AutoReviveController.probeRootStatus()
        if (root.isRootGranted) {
            return runCatching {
                val cmd = if (enable) {
                    "settings put global adb_enabled 1 && settings put global adb_wifi_enabled 1"
                } else {
                    "settings put global adb_wifi_enabled 0"
                }
                val res = Shell.cmd(cmd).exec()
                if (res.isSuccess) {
                    true to if (enable) "已通过 Root 开启无线调试" else "已通过 Root 关闭无线调试"
                } else {
                    openWirelessDebugging(context)
                }
            }.getOrElse {
                openWirelessDebugging(context)
            }
        }
        return openWirelessDebugging(context)
    }
}
