package dev.shizukuhub.privileged

import java.io.BufferedReader
import java.io.InputStreamReader

/**
 * 纯 ADB Shell 命令兜底实现（适用于无法拉起 app_process 的极简手表/车机或代理失败场景）。
 * 同时支持本机 ProcessExecutor 注入与远端 AdbConnection.execCommand 注入。
 */
class ShellFallbackPrivilegedOps(
    private val exec: (String) -> String
) : PrivilegedOps {

    override fun listApps(includeSystem: Boolean, userId: Int): List<AppSummary> {
        val flag = if (includeSystem) "-f -u" else "-f -u -3"
        val raw = exec("pm list packages $flag --user $userId")
        check(raw.lineSequence().any { it.trimStart().startsWith("package:") && it.contains('=') } || (!includeSystem && raw.isBlank())) {
            raw.trim().take(180).ifBlank { "系统没有返回应用列表" }
        }
        val disabledRaw = exec("pm list packages -d --user $userId")
        check(!disabledRaw.startsWith("错误：")) { disabledRaw.trim().take(180) }
        val disabledSet = parsePackageNames(disabledRaw)
        val systemSet = if (includeSystem) {
            val systemRaw = exec("pm list packages -s --user $userId")
            check(!systemRaw.startsWith("错误：")) { systemRaw.trim().take(180) }
            parsePackageNames(systemRaw)
        } else {
            emptySet()
        }
        return parsePackageListWithPaths(raw, disabledSet, systemSet)
    }

    override fun getAppDetail(packageName: String, userId: Int): AppDetail? {
        val quotedPkg = shellQuote(packageName)
        val dump = exec("dumpsys package $quotedPkg")
        check(!dump.startsWith("错误：")) { dump.trim().take(180) }
        if (dump.isBlank() || dump.contains("Unable to find package")) return null
        val pathLine = exec("pm path --user $userId $quotedPkg").lineSequence()
            .firstOrNull { it.trim().startsWith("package:") }
            ?.trim()?.removePrefix("package:").orEmpty()
        val disabledOut = exec("pm list packages -d --user $userId $quotedPkg")
        val isDisabled = disabledOut.lineSequence().any { it.trim() == "package:$packageName" }
        val summary = AppSummary(
            packageName = packageName,
            label = packageName.substringAfterLast('.'),
            versionName = extractVersionName(dump),
            versionCode = extractVersionCode(dump),
            uid = extractUid(dump),
            isSystem = dump.contains("FLAG_SYSTEM") || isSystemApkPath(pathLine),
            isEnabled = !isDisabled,
            sourceDir = pathLine
        )
        val appOpsRaw = exec("appops get --user $userId $quotedPkg")
        val appOps = parseAppOpsOutput(appOpsRaw)
        val components = parseComponentsFromDump(packageName, dump, userId)
        return AppDetail(summary = summary, components = components, appOps = appOps)
    }

    override fun setComponentEnabled(packageName: String, componentName: String, enabled: Boolean, userId: Int): OpResult {
        val verb = if (enabled) "enable" else "disable"
        val out = exec("pm $verb --user $userId ${shellQuote("$packageName/$componentName")}")
        return OpResult(isShellCommandSuccess(out), out.trim())
    }

    override fun setAppOpMode(packageName: String, uid: Int, opName: String, mode: AppOpMode): OpResult {
        val modeWord = when (mode) {
            AppOpMode.ALLOW -> "allow"
            AppOpMode.IGNORE -> "ignore"
            AppOpMode.DENY -> "deny"
            AppOpMode.FOREGROUND -> "foreground"
            AppOpMode.DEFAULT -> "default"
        }
        val userFlag = if (uid >= 0) "--user ${uid / 100000} " else ""
        val out = exec("appops set $userFlag${shellQuote(packageName)} ${shellQuote(opName)} $modeWord")
        return OpResult(isShellCommandSuccess(out), out.trim())
    }

    override fun setAppEnabled(packageName: String, enabled: Boolean, userId: Int): OpResult {
        val cmd = if (enabled) {
            "pm enable --user $userId ${shellQuote(packageName)}"
        } else {
            "pm disable-user --user $userId ${shellQuote(packageName)}"
        }
        val out = exec(cmd)
        val ok = isShellCommandSuccess(out) && (out.contains("new state", ignoreCase = true) || out.isNotBlank())
        return OpResult(ok, out.trim())
    }

    override fun uninstall(packageName: String, keepData: Boolean, userId: Int): OpResult {
        val keepFlag = if (keepData) "-k " else ""
        val out = exec("pm uninstall $keepFlag--user $userId ${shellQuote(packageName)}")
        val ok = isShellCommandSuccess(out) && out.contains("Success", ignoreCase = true)
        return OpResult(ok, out.trim())
    }

    override fun forceStop(packageName: String, userId: Int): OpResult {
        val out = exec("am force-stop --user $userId ${shellQuote(packageName)}")
        return OpResult(isShellCommandSuccess(out), out.trim().ifEmpty { "已强停 $packageName" })
    }

    override fun clearData(packageName: String, userId: Int): OpResult {
        val out = exec("pm clear --user $userId ${shellQuote(packageName)}")
        val ok = isShellCommandSuccess(out) && out.contains("Success", ignoreCase = true)
        return OpResult(ok, out.trim())
    }

    override fun installApks(request: ApkInstallRequest): OpResult {
        if (request.paths.isEmpty()) return OpResult(false, "未提供 APK 文件路径")
        val flags = buildString {
            if (request.replaceExisting) append("-r ")
            if (request.allowDowngrade) append("-d ")
            if (request.grantAllPermissions) append("-g ")
            append("--user ${request.userId}")
        }
        return if (request.paths.size == 1) {
            val out = exec("pm install $flags ${shellQuote(request.paths.first())}")
            OpResult(isShellCommandSuccess(out) && out.contains("Success", ignoreCase = true), out.trim())
        } else {
            val createOut = exec("pm install-create $flags")
            val sessionId = Regex("\\[(\\d+)]").find(createOut)?.groupValues?.get(1)
                ?: return OpResult(false, "install-create 失败: $createOut")
            request.paths.forEachIndexed { idx, path ->
                val writeOut = exec("pm install-write $sessionId split_$idx.apk ${shellQuote(path)}")
                if (!isShellCommandSuccess(writeOut) || !writeOut.contains("Success", ignoreCase = true)) {
                    exec("pm install-abandon $sessionId")
                    return OpResult(false, "写入分包失败 ($path): $writeOut")
                }
            }
            val commitOut = exec("pm install-commit $sessionId")
            val ok = isShellCommandSuccess(commitOut) && commitOut.contains("Success", ignoreCase = true)
            if (!ok) {
                exec("pm install-abandon $sessionId")
            }
            OpResult(ok, commitOut.trim())
        }
    }

    companion object {
        private val ERROR_MARKERS = listOf(
            "错误：",
            "Failure",
            "Unknown package",
            "not found",
            "SecurityException",
            "Error",
            "Exception"
        )

        private val SYSTEM_PATH_PREFIXES = listOf(
            "/system",
            "/system_ext",
            "/product",
            "/vendor",
            "/apex",
            "/odm",
            "/oem"
        )

        private fun isSystemApkPath(path: String): Boolean =
            SYSTEM_PATH_PREFIXES.any { path.startsWith(it) }

        fun isShellCommandSuccess(output: String): Boolean =
            ERROR_MARKERS.none { marker -> output.contains(marker, ignoreCase = true) }

        fun shellQuote(value: String): String = "'${value.replace("'", "'\"'\"'")}'"

        internal fun parsePackageNames(raw: String): Set<String> =
            raw.lineSequence()
                .map { it.trim() }
                .filter { it.startsWith("package:") }
                .map { it.removePrefix("package:").substringAfterLast('=') }
                .toSet()

        internal fun parsePackageListWithPaths(
            raw: String,
            disabledSet: Set<String>,
            systemSet: Set<String>
        ): List<AppSummary> {
            return raw.lineSequence()
                .map { it.trim() }
                .filter { it.startsWith("package:") }
                .mapNotNull { line ->
                    val body = line.removePrefix("package:")
                    val eqIdx = body.lastIndexOf('=')
                    if (eqIdx <= 0 || eqIdx >= body.lastIndex) return@mapNotNull null
                    val path = body.substring(0, eqIdx)
                    val pkg = body.substring(eqIdx + 1)
                    AppSummary(
                        packageName = pkg,
                        label = pkg.substringAfterLast('.'),
                        versionName = "",
                        versionCode = 0L,
                        uid = -1,
                        isSystem = pkg in systemSet || isSystemApkPath(path),
                        isEnabled = pkg !in disabledSet,
                        sourceDir = path
                    )
                }
                .sortedBy { it.packageName }
                .toList()
        }

        internal fun parseAppOpsOutput(raw: String): List<AppOpEntry> {
            val regex = Regex("^([A-Z0-9_]+):\\s*([a-zA-Z]+)")
            val result = mutableListOf<AppOpEntry>()
            for (line in raw.lineSequence()) {
                val trimmed = line.trim()
                val match = regex.find(trimmed) ?: continue
                val opName = match.groupValues[1]
                val modeStr = match.groupValues[2]
                if (opName == "Uid") continue
                result += AppOpEntry(
                    opCode = -1,
                    opName = opName,
                    mode = AppOpMode.fromName(modeStr)
                )
            }
            return result
        }

        internal fun parseComponentsFromDump(packageName: String, dump: String, userId: Int = 0): List<ComponentEntry> {
            var targetUser = false
            var inDisabled = false
            val disabled = mutableSetOf<String>()
            for (line in dump.lineSequence()) {
                val item = line.trim()
                when {
                    item.startsWith("User ") -> {
                        targetUser = item.startsWith("User $userId:")
                        inDisabled = false
                    }
                    targetUser && item == "disabledComponents:" -> inDisabled = true
                    inDisabled && item.isNotEmpty() && !item.contains(' ') && !item.endsWith(':') ->
                        disabled += if (item.startsWith('.')) packageName + item else item
                    else -> inDisabled = false
                }
            }
            val entries = linkedMapOf<String, ComponentEntry>()
            var currentKind: ComponentKind? = null
            val compRegex = Regex("([a-zA-Z0-9_.$]+/[a-zA-Z0-9_.$]+)")
            for (line in dump.lineSequence()) {
                val trimmed = line.trim()
                when {
                    trimmed.startsWith("Activity Resolver Table:") -> currentKind = ComponentKind.ACTIVITY
                    trimmed.startsWith("Service Resolver Table:") -> currentKind = ComponentKind.SERVICE
                    trimmed.startsWith("Receiver Resolver Table:") -> currentKind = ComponentKind.RECEIVER
                    trimmed.startsWith("ContentProvider Authorities:") || trimmed.startsWith("Registered ContentProviders:") -> currentKind = ComponentKind.PROVIDER
                    trimmed.startsWith("Packages:") || trimmed.startsWith("Permissions:") || trimmed.startsWith("Key Set Manager:") -> currentKind = null
                }
                val kind = currentKind ?: continue
                val match = compRegex.find(trimmed) ?: continue
                val full = match.groupValues[1]
                if (!full.startsWith("$packageName/")) continue
                val cls = full.substringAfter('/')
                val normalized = if (cls.startsWith('.')) packageName + cls else cls
                entries.putIfAbsent(
                    "$kind:$normalized",
                    ComponentEntry(
                        name = normalized,
                        shortName = normalized.substringAfterLast('.'),
                        kind = kind,
                        enabled = normalized !in disabled,
                        exported = false
                    )
                )
            }
            return entries.values.toList()
        }

        private fun extractVersionName(dump: String): String =
            Regex("versionName=([^\\s]+)").find(dump)?.groupValues?.get(1).orEmpty()

        private fun extractVersionCode(dump: String): Long =
            Regex("versionCode=(\\d+)").find(dump)?.groupValues?.get(1)?.toLongOrNull() ?: 0L

        private fun extractUid(dump: String): Int =
            Regex("userId=(\\d+)").find(dump)?.groupValues?.get(1)?.toIntOrNull() ?: -1

        fun runLocalSh(command: String): String {
            return runCatching {
                val proc = ProcessBuilder("sh", "-c", command).redirectErrorStream(true).start()
                val text = BufferedReader(InputStreamReader(proc.inputStream)).use { it.readText() }
                proc.waitFor()
                text
            }.getOrElse { "Error: ${it.message}" }
        }
    }
}
