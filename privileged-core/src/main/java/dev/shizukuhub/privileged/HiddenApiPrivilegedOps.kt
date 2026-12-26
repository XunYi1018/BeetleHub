package dev.shizukuhub.privileged

import android.content.ComponentName
import android.content.pm.ApplicationInfo
import android.content.pm.IPackageManager
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.ServiceManager
import android.util.Log
import com.android.internal.app.IAppOpsService

private const val TAG = "HiddenApiPrivOps"

/**
 * 运行于 uid=2000（本机 Shizuku UserService 或远端 app_process remote_agent.dex）的特权实现。
 * 优先直接调用 IPackageManager / IAppOpsService Binder，遇到 ROM/API 差异时回退 ShellFallback。
 */
class HiddenApiPrivilegedOps : PrivilegedOps {

    private val shellFallback = ShellFallbackPrivilegedOps { cmd ->
        ShellFallbackPrivilegedOps.runLocalSh(cmd)
    }

    private val packageManagerService: IPackageManager? by lazy {
        runCatching {
            IPackageManager.Stub.asInterface(ServiceManager.getService("package"))
        }.onFailure {
            Log.w(TAG, "IPackageManager lookup failed: ${it.message}")
        }.getOrNull()
    }

    private val appOpsService: IAppOpsService? by lazy {
        runCatching {
            IAppOpsService.Stub.asInterface(ServiceManager.getService("appops"))
        }.onFailure {
            Log.w(TAG, "IAppOpsService lookup failed: ${it.message}")
        }.getOrNull()
    }

    @Suppress("UNCHECKED_CAST")
    override fun listApps(includeSystem: Boolean, userId: Int): List<AppSummary> {
        val pm = packageManagerService ?: return shellFallback.listApps(includeSystem, userId)
        return runCatching {
            val slice = pm.getInstalledPackages(0L, userId)
            val list = (slice?.list as? List<PackageInfo>).orEmpty()
            list.mapNotNull { pi ->
                val ai = pi.applicationInfo ?: return@mapNotNull null
                val isSystem = (ai.flags and ApplicationInfo.FLAG_SYSTEM) != 0
                if (!includeSystem && isSystem) return@mapNotNull null
                AppSummary(
                    packageName = pi.packageName,
                    label = pi.packageName.substringAfterLast('.'),
                    versionName = pi.versionName.orEmpty(),
                    versionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) pi.longVersionCode else @Suppress("DEPRECATION") pi.versionCode.toLong(),
                    uid = ai.uid,
                    isSystem = isSystem,
                    isEnabled = ai.enabled,
                    sourceDir = ai.sourceDir.orEmpty()
                )
            }.sortedBy { it.packageName }
        }.getOrElse {
            Log.w(TAG, "getInstalledPackages fallback: ${it.message}")
            shellFallback.listApps(includeSystem, userId)
        }
    }

    override fun getAppDetail(packageName: String, userId: Int): AppDetail? {
        val pm = packageManagerService ?: return shellFallback.getAppDetail(packageName, userId)
        return runCatching {
            val flags = (PackageManager.GET_ACTIVITIES or
                PackageManager.GET_SERVICES or
                PackageManager.GET_RECEIVERS or
                PackageManager.GET_PROVIDERS or
                PackageManager.MATCH_DISABLED_COMPONENTS).toLong()
            val pi = pm.getPackageInfo(packageName, flags, userId) ?: return null
            val ai = pi.applicationInfo ?: return null
            val summary = AppSummary(
                packageName = pi.packageName,
                label = pi.packageName.substringAfterLast('.'),
                versionName = pi.versionName.orEmpty(),
                versionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) pi.longVersionCode else @Suppress("DEPRECATION") pi.versionCode.toLong(),
                uid = ai.uid,
                isSystem = (ai.flags and ApplicationInfo.FLAG_SYSTEM) != 0,
                isEnabled = ai.enabled,
                sourceDir = ai.sourceDir.orEmpty()
            )
            val components = mutableListOf<ComponentEntry>()
            pi.activities?.forEach { info ->
                components += ComponentEntry(
                    name = info.name,
                    shortName = info.name.substringAfterLast('.'),
                    kind = ComponentKind.ACTIVITY,
                    enabled = isComponentEnabled(pm, packageName, info.name, info.enabled, userId),
                    exported = info.exported
                )
            }
            pi.services?.forEach { info ->
                components += ComponentEntry(
                    name = info.name,
                    shortName = info.name.substringAfterLast('.'),
                    kind = ComponentKind.SERVICE,
                    enabled = isComponentEnabled(pm, packageName, info.name, info.enabled, userId),
                    exported = info.exported
                )
            }
            pi.receivers?.forEach { info ->
                components += ComponentEntry(
                    name = info.name,
                    shortName = info.name.substringAfterLast('.'),
                    kind = ComponentKind.RECEIVER,
                    enabled = isComponentEnabled(pm, packageName, info.name, info.enabled, userId),
                    exported = info.exported
                )
            }
            pi.providers?.forEach { info ->
                components += ComponentEntry(
                    name = info.name,
                    shortName = info.name.substringAfterLast('.'),
                    kind = ComponentKind.PROVIDER,
                    enabled = isComponentEnabled(pm, packageName, info.name, info.enabled, userId),
                    exported = info.exported
                )
            }
            val appOps = ShellFallbackPrivilegedOps.parseAppOpsOutput(
                ShellFallbackPrivilegedOps.runLocalSh("appops get --user $userId ${ShellFallbackPrivilegedOps.shellQuote(packageName)}")
            )
            val splits = ai.splitSourceDirs?.toList().orEmpty()
            AppDetail(summary = summary, components = components, appOps = appOps, splitSourceDirs = splits)
        }.getOrElse {
            Log.w(TAG, "getAppDetail fallback for $packageName: ${it.message}")
            shellFallback.getAppDetail(packageName, userId)
        }
    }

    private fun isComponentEnabled(
        pm: IPackageManager,
        pkg: String,
        cls: String,
        defaultEnabled: Boolean,
        userId: Int
    ): Boolean {
        return runCatching {
            val method = pm.javaClass.getMethod(
                "getComponentEnabledSetting",
                ComponentName::class.java,
                Int::class.javaPrimitiveType
            )
            when (method.invoke(pm, ComponentName(pkg, cls), userId) as Int) {
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> true
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER,
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED_UNTIL_USED -> false
                else -> defaultEnabled
            }
        }.getOrDefault(defaultEnabled)
    }

    override fun setComponentEnabled(packageName: String, componentName: String, enabled: Boolean, userId: Int): OpResult {
        val pm = packageManagerService ?: return shellFallback.setComponentEnabled(packageName, componentName, enabled, userId)
        return runCatching {
            val state = if (enabled) {
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED
            } else {
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED
            }
            val component = ComponentName(packageName, componentName)
            val invoked = invokeSetComponentEnabled(pm, component, state, PackageManager.DONT_KILL_APP, userId)
            if (!invoked) return shellFallback.setComponentEnabled(packageName, componentName, enabled, userId)
            OpResult(true, if (enabled) "已启用组件" else "已禁用组件")
        }.getOrElse {
            shellFallback.setComponentEnabled(packageName, componentName, enabled, userId)
        }
    }

    override fun setAppOpMode(packageName: String, uid: Int, opName: String, mode: AppOpMode): OpResult {
        return shellFallback.setAppOpMode(packageName, uid, opName, mode)
    }

    override fun setAppEnabled(packageName: String, enabled: Boolean, userId: Int): OpResult {
        val pm = packageManagerService ?: return shellFallback.setAppEnabled(packageName, enabled, userId)
        return runCatching {
            val state = if (enabled) {
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED
            } else {
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER
            }
            val invoked = invokeSetApplicationEnabled(pm, packageName, state, 0, userId)
            if (!invoked) return shellFallback.setAppEnabled(packageName, enabled, userId)
            OpResult(true, if (enabled) "已解冻 $packageName" else "已冻结 $packageName")
        }.getOrElse {
            shellFallback.setAppEnabled(packageName, enabled, userId)
        }
    }

    private fun invokeSetComponentEnabled(
        pm: IPackageManager,
        component: ComponentName,
        newState: Int,
        flags: Int,
        userId: Int
    ): Boolean {
        val methods = pm.javaClass.methods.filter { it.name == "setComponentEnabledSetting" }
        methods.firstOrNull { it.parameterTypes.size == 5 }?.let { m ->
            m.invoke(pm, component, newState, flags, userId, "com.android.shell")
            return true
        }
        methods.firstOrNull { it.parameterTypes.size == 4 }?.let { m ->
            m.invoke(pm, component, newState, flags, userId)
            return true
        }
        return false
    }

    private fun invokeSetApplicationEnabled(
        pm: IPackageManager,
        packageName: String,
        newState: Int,
        flags: Int,
        userId: Int
    ): Boolean {
        val methods = pm.javaClass.methods.filter { it.name == "setApplicationEnabledSetting" }
        methods.firstOrNull { it.parameterTypes.size == 5 }?.let { m ->
            m.invoke(pm, packageName, newState, flags, userId, "com.android.shell")
            return true
        }
        methods.firstOrNull { it.parameterTypes.size == 4 }?.let { m ->
            m.invoke(pm, packageName, newState, flags, userId)
            return true
        }
        return false
    }

    override fun uninstall(packageName: String, keepData: Boolean, userId: Int): OpResult =
        shellFallback.uninstall(packageName, keepData, userId)

    override fun forceStop(packageName: String, userId: Int): OpResult =
        shellFallback.forceStop(packageName, userId)

    override fun clearData(packageName: String, userId: Int): OpResult =
        shellFallback.clearData(packageName, userId)

    override fun installApks(request: ApkInstallRequest): OpResult =
        shellFallback.installApks(request)
}
