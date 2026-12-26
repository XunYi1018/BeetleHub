package dev.shizukuhub.privileged

enum class ComponentKind {
    ACTIVITY,
    SERVICE,
    RECEIVER,
    PROVIDER
}

enum class AppOpMode(val rawMode: Int, val label: String) {
    ALLOW(0, "允许"),
    IGNORE(1, "忽略"),
    DENY(2, "拒绝"),
    DEFAULT(3, "默认"),
    FOREGROUND(4, "仅前台");

    companion object {
        fun fromRaw(raw: Int): AppOpMode = entries.firstOrNull { it.rawMode == raw } ?: DEFAULT
        fun fromName(name: String): AppOpMode = when (name.trim().lowercase()) {
            "allow" -> ALLOW
            "ignore" -> IGNORE
            "deny", "errored" -> DENY
            "foreground" -> FOREGROUND
            else -> DEFAULT
        }
    }
}

data class AppSummary(
    val packageName: String,
    val label: String,
    val versionName: String,
    val versionCode: Long,
    val uid: Int,
    val isSystem: Boolean,
    val isEnabled: Boolean,
    val sourceDir: String,
    val iconBase64: String? = null
)

data class ComponentEntry(
    val name: String,
    val shortName: String,
    val kind: ComponentKind,
    val enabled: Boolean,
    val exported: Boolean
)

data class AppOpEntry(
    val opCode: Int,
    val opName: String,
    val mode: AppOpMode
)

data class AppDetail(
    val summary: AppSummary,
    val components: List<ComponentEntry>,
    val appOps: List<AppOpEntry>,
    val splitSourceDirs: List<String> = emptyList()
)

data class ApkInstallRequest(
    val paths: List<String>,
    val replaceExisting: Boolean = true,
    val allowDowngrade: Boolean = false,
    val grantAllPermissions: Boolean = false,
    val userId: Int = 0
)

data class OpResult(
    val success: Boolean,
    val message: String = ""
)

/**
 * 本机（Shizuku UserService）与远端（remote_agent.dex / Shell 兜底）统一的特权应用管控契约。
 */
interface PrivilegedOps {
    fun listApps(includeSystem: Boolean = true, userId: Int = 0): List<AppSummary>
    fun getAppDetail(packageName: String, userId: Int = 0): AppDetail?
    fun setComponentEnabled(packageName: String, componentName: String, enabled: Boolean, userId: Int = 0): OpResult
    fun setAppOpMode(packageName: String, uid: Int, opName: String, mode: AppOpMode): OpResult
    fun setAppEnabled(packageName: String, enabled: Boolean, userId: Int = 0): OpResult
    fun uninstall(packageName: String, keepData: Boolean = false, userId: Int = 0): OpResult
    fun forceStop(packageName: String, userId: Int = 0): OpResult
    fun clearData(packageName: String, userId: Int = 0): OpResult
    fun installApks(request: ApkInstallRequest): OpResult
}
