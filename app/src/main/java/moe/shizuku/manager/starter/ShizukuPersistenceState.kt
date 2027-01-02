package moe.shizuku.manager.starter

enum class ShizukuPersistenceTier {
    NOT_RUNNING_USB_DEBUG_OFF,
    NOT_RUNNING_USB_DEBUG_ON,
    RUNNING_ROOT,
    RUNNING_ADB_USB_DEBUG_ON,
    RUNNING_ADB_USB_DEBUG_OFF,
    RUNNING_OTHER_UID
}

data class ShizukuPersistenceAdvice(
    val tier: ShizukuPersistenceTier,
    val methodLabel: String,
    val heroSummary: String,
    val needsUsbDebugWarning: Boolean,
    val usbDebugActionNote: String? = null,
    val preStartUsbDebugHint: String? = null,
    val activationSuccessMessage: String,
    val tileRunningSubtitle: String
)

fun wirelessActivationSuccessMessage(usbDebugEnabled: Boolean): String =
    if (usbDebugEnabled) {
        "Shizuku 已启动（已开启 USB 调试），关闭无线调试或断开 Wi-Fi 通常仍可使用"
    } else {
        "Shizuku 已启动，但未开启「USB 调试」：关闭无线调试或断开 Wi-Fi 会立即停止服务，建议开启 USB 调试后再点一次启动"
    }

fun evaluateShizukuPersistence(
    shizukuRunning: Boolean,
    shizukuUid: Int,
    usbDebugEnabled: Boolean,
    wirelessDebugEnabled: Boolean
): ShizukuPersistenceAdvice {
    if (!shizukuRunning) {
        return if (!usbDebugEnabled) {
            val hint = if (wirelessDebugEnabled) {
                "已开启无线调试，建议同时开启「USB 调试」后再启动，否则关闭无线调试或断开 Wi-Fi 时服务会随之停止。"
            } else {
                "建议同时开启「USB 调试」与「无线调试」，未开启 USB 调试时，关闭无线调试或断开 Wi-Fi 会立即停止服务。"
            }
            ShizukuPersistenceAdvice(
                tier = ShizukuPersistenceTier.NOT_RUNNING_USB_DEBUG_OFF,
                methodLabel = "ADB",
                heroSummary = "",
                needsUsbDebugWarning = false,
                preStartUsbDebugHint = hint,
                activationSuccessMessage = wirelessActivationSuccessMessage(false),
                tileRunningSubtitle = "通过无线调试启动"
            )
        } else {
            ShizukuPersistenceAdvice(
                tier = ShizukuPersistenceTier.NOT_RUNNING_USB_DEBUG_ON,
                methodLabel = "ADB",
                heroSummary = "",
                needsUsbDebugWarning = false,
                activationSuccessMessage = wirelessActivationSuccessMessage(true),
                tileRunningSubtitle = "通过无线调试启动"
            )
        }
    }

    return when (shizukuUid) {
        0 -> ShizukuPersistenceAdvice(
            tier = ShizukuPersistenceTier.RUNNING_ROOT,
            methodLabel = "Root",
            heroSummary = "Root · UID 0   独立于调试服务运行，关闭无线调试或断网均不受影响，设备重启后需重新启动。",
            needsUsbDebugWarning = false,
            activationSuccessMessage = "Shizuku 已启动（Root · UID 0），关闭无线调试或断网均不受影响",
            tileRunningSubtitle = "运行中"
        )
        2000 -> if (usbDebugEnabled) {
            ShizukuPersistenceAdvice(
                tier = ShizukuPersistenceTier.RUNNING_ADB_USB_DEBUG_ON,
                methodLabel = "ADB",
                heroSummary = "ADB · UID 2000   已开启 USB 调试，断开 Wi-Fi 或关闭无线调试通常仍可使用（需保持开发者选项与 USB 调试开启；设备重启或部分厂商系统回收调试进程除外）。",
                needsUsbDebugWarning = false,
                activationSuccessMessage = wirelessActivationSuccessMessage(true),
                tileRunningSubtitle = "运行中"
            )
        } else {
            ShizukuPersistenceAdvice(
                tier = ShizukuPersistenceTier.RUNNING_ADB_USB_DEBUG_OFF,
                methodLabel = "ADB",
                heroSummary = "ADB · UID 2000   未开启「USB 调试」：关闭无线调试或断开 Wi-Fi 会立即停止服务。",
                needsUsbDebugWarning = true,
                usbDebugActionNote = "首次开启 USB 调试时系统会重置一次调试服务。开启后若服务停止，返回虫枢点一次「启动 Shizuku」即可免配对恢复，此后关闭无线调试或断网仍可运行。",
                activationSuccessMessage = wirelessActivationSuccessMessage(false),
                tileRunningSubtitle = "运行中（勿关无线调试）"
            )
        }
        else -> ShizukuPersistenceAdvice(
            tier = ShizukuPersistenceTier.RUNNING_OTHER_UID,
            methodLabel = "Binder",
            heroSummary = "Binder · UID $shizukuUid   服务已运行，设备重启后需重新启动。",
            needsUsbDebugWarning = false,
            activationSuccessMessage = "Shizuku 已启动，服务已就绪",
            tileRunningSubtitle = "运行中"
        )
    }
}

fun formatShizukuTileSubtitle(
    shizukuRunning: Boolean,
    shizukuUid: Int,
    usbDebugEnabled: Boolean,
    wirelessDebugEnabled: Boolean = false,
    idleMessage: String? = null
): String {
    if (shizukuRunning) {
        return evaluateShizukuPersistence(
            shizukuRunning = true,
            shizukuUid = shizukuUid,
            usbDebugEnabled = usbDebugEnabled,
            wirelessDebugEnabled = wirelessDebugEnabled
        ).tileRunningSubtitle
    }
    return idleMessage ?: "通过无线调试启动"
}
