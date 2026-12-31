package dev.shizukuhub.privileged

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PrivilegedCoreTest {

    @Test
    fun codec_roundTripsRequestAndResponse() {
        val req = AgentRequest(
            id = 42L,
            method = AgentMethods.SET_COMPONENT_ENABLED,
            params = AgentCodec.paramsOf("packageName" to "com.example.app", "enabled" to false)
        )
        val encoded = AgentCodec.encodeRequest(req)
        val decoded = AgentCodec.decodeRequest(encoded)
        assertEquals(42L, decoded.id)
        assertEquals(AgentMethods.SET_COMPONENT_ENABLED, decoded.method)
        assertEquals("com.example.app", decoded.params["packageName"]?.asString)
        assertFalse(decoded.params["enabled"]!!.asBoolean)

        val apps = listOf(
            AppSummary("com.example.a", "A", "1.0", 1, 10001, false, true, "/data/app/a.apk")
        )
        val resp = AgentResponse(42L, true, AgentCodec.gson.toJsonTree(apps))
        val roundTripped = AgentCodec.decodeResponse(AgentCodec.encodeResponse(resp))
        assertTrue(roundTripped.ok)
        val decodedApps: List<AppSummary> = AgentCodec.decodeData(roundTripped)
        assertEquals(1, decodedApps.size)
        assertEquals("com.example.a", decodedApps.first().packageName)
    }

    @Test
    fun shellParser_parsesPackagesAndAppOps() {
        val raw = """
            package:/data/app/com.foo/base.apk=com.foo
            package:/system/app/Bar/Bar.apk=com.bar
        """.trimIndent()
        val parsed = ShellFallbackPrivilegedOps.parsePackageListWithPaths(
            raw = raw,
            disabledSet = setOf("com.foo"),
            systemSet = setOf("com.bar")
        )
        assertEquals(2, parsed.size)
        val bar = parsed.first { it.packageName == "com.bar" }
        val foo = parsed.first { it.packageName == "com.foo" }
        assertTrue(bar.isSystem)
        assertTrue(bar.isEnabled)
        assertFalse(foo.isSystem)
        assertFalse(foo.isEnabled)

        val ops = ShellFallbackPrivilegedOps.parseAppOpsOutput(
            """
            Uid mode: COARSE_LOCATION: foreground
            CAMERA: allow; time=+5m
            RECORD_AUDIO: ignore
            RUN_ANY_IN_BACKGROUND: deny
            """.trimIndent()
        )
        assertEquals(3, ops.size)
        assertEquals(AppOpMode.ALLOW, ops[0].mode)
        assertEquals(AppOpMode.IGNORE, ops[1].mode)
        assertEquals(AppOpMode.DENY, ops[2].mode)
    }

    @Test
    fun listApps_reportsShellFailuresButAllowsEmptyUserList() {
        val broken = ShellFallbackPrivilegedOps { "错误：命令执行超时" }
        val failure = runCatching { broken.listApps(true, 0) }.exceptionOrNull()
        check(failure is IllegalStateException && failure.message!!.contains("超时"))
        val empty = ShellFallbackPrivilegedOps { "" }
        check(empty.listApps(false, 0).isEmpty())
        check(runCatching { empty.listApps(true, 0) }.isFailure)
    }

    @Test
    fun shellQuote_escapesSingleQuotesAndSpecialChars() {
        assertEquals("'com.example.app'", ShellFallbackPrivilegedOps.shellQuote("com.example.app"))
        assertEquals("'a'\"'\"'b; rm -rf /'", ShellFallbackPrivilegedOps.shellQuote("a'b; rm -rf /"))
        assertEquals("''", ShellFallbackPrivilegedOps.shellQuote(""))
    }

    @Test
    fun shellErrorDetection_catchesChineseAndEnglishFailures() {
        val ops = ShellFallbackPrivilegedOps { cmd ->
            when {
                cmd.startsWith("pm disable-user") -> "SecurityException: denied"
                cmd.startsWith("pm disable --user") -> "Component not found"
                cmd.startsWith("pm enable") -> "Unknown package: com.missing"
                cmd.startsWith("am force-stop") -> "错误：Shizuku 服务未启动"
                cmd.startsWith("pm clear") -> "Failed"
                cmd.startsWith("pm uninstall") -> "Failure [DELETE_FAILED_INTERNAL_ERROR]"
                else -> "Error: boom"
            }
        }
        assertFalse(ops.setAppEnabled("com.missing", enabled = true, userId = 0).success)
        assertFalse(ops.forceStop("com.foo", userId = 0).success)
        assertFalse(ops.clearData("com.foo", userId = 0).success)
        assertFalse(ops.uninstall("com.foo", keepData = false, userId = 0).success)
        assertFalse(ops.setComponentEnabled("com.foo", "com.foo.Bar", enabled = false, userId = 0).success)
        assertFalse(ShellFallbackPrivilegedOps.isShellCommandSuccess("SecurityException: nope"))
        assertFalse(ShellFallbackPrivilegedOps.isShellCommandSuccess("Package com.x not found"))
        assertTrue(ShellFallbackPrivilegedOps.isShellCommandSuccess("Package com.foo new state: enabled"))
    }

    @Test
    fun setAppOpMode_passesUserFromUidWhenValid() {
        val commands = mutableListOf<String>()
        val ops = ShellFallbackPrivilegedOps { cmd ->
            commands += cmd
            ""
        }
        val r1 = ops.setAppOpMode("com.example.work", uid = 1010123, opName = "CAMERA", mode = AppOpMode.IGNORE)
        assertTrue(r1.success)
        assertEquals("appops set --user 10 'com.example.work' 'CAMERA' ignore", commands.last())

        val r2 = ops.setAppOpMode("com.example.unknown", uid = -1, opName = "CAMERA", mode = AppOpMode.ALLOW)
        assertTrue(r2.success)
        assertEquals("appops set 'com.example.unknown' 'CAMERA' allow", commands.last())
    }

    @Test
    fun installApks_abandonsSessionOnWriteAndCommitFailure() {
        val writeFailCmds = mutableListOf<String>()
        val writeFailOps = ShellFallbackPrivilegedOps { cmd ->
            writeFailCmds += cmd
            when {
                cmd.startsWith("pm install-create") -> "Success: created install session [12345]"
                cmd.startsWith("pm install-write") -> "Failure [INSTALL_FAILED_INVALID_APK]"
                else -> "Success"
            }
        }
        val writeRes = writeFailOps.installApks(ApkInstallRequest(listOf("/data/local/tmp/a.apk", "/data/local/tmp/b.apk")))
        assertFalse(writeRes.success)
        assertTrue(writeFailCmds.contains("pm install-abandon 12345"))

        val commitFailCmds = mutableListOf<String>()
        val commitFailOps = ShellFallbackPrivilegedOps { cmd ->
            commitFailCmds += cmd
            when {
                cmd.startsWith("pm install-create") -> "Success: created install session [67890]"
                cmd.startsWith("pm install-write") -> "Success: streamed 100 bytes"
                cmd.startsWith("pm install-commit") -> "Failure [INSTALL_FAILED_VERSION_DOWNGRADE]"
                else -> "Success"
            }
        }
        val commitRes = commitFailOps.installApks(ApkInstallRequest(listOf("/data/local/tmp/a.apk", "/data/local/tmp/b.apk")))
        assertFalse(commitRes.success)
        assertTrue(commitFailCmds.contains("pm install-abandon 67890"))
    }

    @Test
    fun parseComponentsFromDump_extractsAndNormalizesEntries() {
        val dump = """
            Activity Resolver Table:
              com.example.app/.MainActivity filter abc
            Service Resolver Table:
              com.example.app/com.example.app.SyncService filter def
            Receiver Resolver Table:
              com.example.app/.BootReceiver filter ghi
            Registered ContentProviders:
              com.example.app/com.example.app.DataProvider:
            Packages:
              com.example.app/.IgnoredAfterPackagesSection
        """.trimIndent()
        val components = ShellFallbackPrivilegedOps.parseComponentsFromDump("com.example.app", dump)
        assertEquals(4, components.size)
        assertTrue(components.any { it.kind == ComponentKind.ACTIVITY && it.name == "com.example.app.MainActivity" })
        assertTrue(components.any { it.kind == ComponentKind.SERVICE && it.name == "com.example.app.SyncService" })
        assertTrue(components.any { it.kind == ComponentKind.RECEIVER && it.name == "com.example.app.BootReceiver" })
        assertTrue(components.any { it.kind == ComponentKind.PROVIDER && it.name == "com.example.app.DataProvider" })
    }
    @org.junit.Test
    fun reviewComponentState() {
        val ops = ShellFallbackPrivilegedOps { cmd ->
            if (cmd.startsWith("dumpsys")) "Activity Resolver Table:\n test.fake/.MainActivity\nPackages:\n  User 0:\n    disabledComponents:\n      test.fake.MainActivity\n" else ""
        }
        org.junit.Assert.assertFalse("disabled shown as enabled",ops.getAppDetail("test.fake",0)!!.components.single().enabled)
    }

    @Test
    fun listApps_rejectsDisabledAndSystemErrorOutputs() {
        val disabledFail = ShellFallbackPrivilegedOps { cmd ->
            if (cmd.contains("-d")) "错误：命令执行超时 (30s)" else "package:/data/app/a/base.apk=com.a"
        }
        assertTrue(runCatching { disabledFail.listApps(true, 0) }.isFailure)

        val systemFail = ShellFallbackPrivilegedOps { cmd ->
            when {
                cmd.contains("-s") -> "错误：Shizuku 服务未启动"
                cmd.contains("-d") -> ""
                else -> "package:/data/app/a/base.apk=com.a"
            }
        }
        assertTrue(runCatching { systemFail.listApps(true, 0) }.isFailure)
    }

    @Test
    fun getAppDetail_rejectsShellErrorOutput() {
        val ops = ShellFallbackPrivilegedOps { "错误：读取输出失败" }
        assertTrue(runCatching { ops.getAppDetail("com.example.app", 0) }.isFailure)
    }

    @Test
    fun parseComponentsFromDump_handlesCrossPackageDisabledComponent() {
        val dump = """
            Activity Resolver Table:
              moe.shizuku.privileged.api/moe.shizuku.manager.MainActivity filter abc
            Packages:
              User 0:
                disabledComponents:
                  moe.shizuku.manager.MainActivity
        """.trimIndent()
        val components = ShellFallbackPrivilegedOps.parseComponentsFromDump("moe.shizuku.privileged.api", dump, 0)
        assertEquals(1, components.size)
        assertFalse(components.single().enabled)
    }
}
