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
}
