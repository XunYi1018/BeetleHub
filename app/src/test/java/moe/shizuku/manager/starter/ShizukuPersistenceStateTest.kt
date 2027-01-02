package moe.shizuku.manager.starter

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ShizukuPersistenceStateTest {

    @Test
    fun notRunningWithBothDebugOffShowsPreStartAdvice() {
        val advice = evaluateShizukuPersistence(
            shizukuRunning = false,
            shizukuUid = -1,
            usbDebugEnabled = false,
            wirelessDebugEnabled = false
        )
        assertEquals(ShizukuPersistenceTier.NOT_RUNNING_USB_DEBUG_OFF, advice.tier)
        assertFalse(advice.needsUsbDebugWarning)
        assertNull(advice.usbDebugActionNote)
        assertNotNull(advice.preStartUsbDebugHint)
        assertTrue(advice.preStartUsbDebugHint!!.contains("USB 调试"))
        assertTrue(advice.preStartUsbDebugHint!!.contains("无线调试"))
        assertFalse(advice.heroSummary.contains("本机可断网使用"))
        assertFalse(advice.activationSuccessMessage.contains("本机可断网使用"))
        assertEquals("通过无线调试启动", advice.tileRunningSubtitle)
    }

    @Test
    fun notRunningWithWirelessOnAndUsbOffAdvisesEnablingUsbDebug() {
        val advice = evaluateShizukuPersistence(
            shizukuRunning = false,
            shizukuUid = -1,
            usbDebugEnabled = false,
            wirelessDebugEnabled = true
        )
        assertEquals(ShizukuPersistenceTier.NOT_RUNNING_USB_DEBUG_OFF, advice.tier)
        assertFalse(advice.needsUsbDebugWarning)
        assertNotNull(advice.preStartUsbDebugHint)
        assertTrue(advice.preStartUsbDebugHint!!.contains("已开启无线调试"))
        assertTrue(advice.preStartUsbDebugHint!!.contains("USB 调试"))
    }

    @Test
    fun notRunningWithUsbDebugOnHasNoPreStartWarning() {
        val advice = evaluateShizukuPersistence(
            shizukuRunning = false,
            shizukuUid = -1,
            usbDebugEnabled = true,
            wirelessDebugEnabled = false
        )
        assertEquals(ShizukuPersistenceTier.NOT_RUNNING_USB_DEBUG_ON, advice.tier)
        assertFalse(advice.needsUsbDebugWarning)
        assertNull(advice.preStartUsbDebugHint)
        assertNull(advice.usbDebugActionNote)
        assertTrue(advice.activationSuccessMessage.contains("已开启 USB 调试"))
    }

    @Test
    fun rootRunningIsIndependentRegardlessOfUsbDebug() {
        listOf(false, true).forEach { usbOn ->
            val advice = evaluateShizukuPersistence(
                shizukuRunning = true,
                shizukuUid = 0,
                usbDebugEnabled = usbOn,
                wirelessDebugEnabled = false
            )
            assertEquals(ShizukuPersistenceTier.RUNNING_ROOT, advice.tier)
            assertEquals("Root", advice.methodLabel)
            assertFalse(advice.needsUsbDebugWarning)
            assertNull(advice.usbDebugActionNote)
            assertNull(advice.preStartUsbDebugHint)
            assertTrue(advice.heroSummary.contains("Root · UID 0"))
            assertTrue(advice.heroSummary.contains("关闭无线调试或断网均不受影响"))
            assertEquals("运行中", advice.tileRunningSubtitle)
        }
    }

    @Test
    fun adbRunningWithUsbDebugOnExplainsPersistence() {
        val advice = evaluateShizukuPersistence(
            shizukuRunning = true,
            shizukuUid = 2000,
            usbDebugEnabled = true,
            wirelessDebugEnabled = false
        )
        assertEquals(ShizukuPersistenceTier.RUNNING_ADB_USB_DEBUG_ON, advice.tier)
        assertEquals("ADB", advice.methodLabel)
        assertFalse(advice.needsUsbDebugWarning)
        assertNull(advice.usbDebugActionNote)
        assertNull(advice.preStartUsbDebugHint)
        assertTrue(advice.heroSummary.contains("ADB · UID 2000"))
        assertTrue(advice.heroSummary.contains("已开启 USB 调试"))
        assertTrue(advice.activationSuccessMessage.contains("已开启 USB 调试"))
        assertEquals("运行中", advice.tileRunningSubtitle)
    }

    @Test
    fun adbRunningWithUsbDebugOffWarnsAndNeverClaimsOfflineSafety() {
        val advice = evaluateShizukuPersistence(
            shizukuRunning = true,
            shizukuUid = 2000,
            usbDebugEnabled = false,
            wirelessDebugEnabled = true
        )
        assertEquals(ShizukuPersistenceTier.RUNNING_ADB_USB_DEBUG_OFF, advice.tier)
        assertEquals("ADB", advice.methodLabel)
        assertTrue(advice.needsUsbDebugWarning)
        assertEquals(
            "ADB · UID 2000   未开启「USB 调试」：关闭无线调试或断开 Wi-Fi 会立即停止服务。",
            advice.heroSummary
        )
        assertFalse(advice.heroSummary.contains("本机可断网使用"))
        assertNotNull(advice.usbDebugActionNote)
        assertTrue(advice.usbDebugActionNote!!.contains("重置"))
        assertTrue(advice.usbDebugActionNote!!.contains("免配对恢复"))
        assertFalse(advice.activationSuccessMessage.contains("本机可断网使用"))
        assertTrue(advice.activationSuccessMessage.contains("未开启「USB 调试」"))
        assertTrue(advice.activationSuccessMessage.contains("关闭无线调试或断开 Wi-Fi 会立即停止服务"))
        assertEquals("运行中（勿关无线调试）", advice.tileRunningSubtitle)
    }

    @Test
    fun otherUidRunningUsesBinderLabelWithoutOfflineClaim() {
        listOf(10123, -1).forEach { uid ->
            val advice = evaluateShizukuPersistence(
                shizukuRunning = true,
                shizukuUid = uid,
                usbDebugEnabled = false,
                wirelessDebugEnabled = false
            )
            assertEquals(ShizukuPersistenceTier.RUNNING_OTHER_UID, advice.tier)
            assertEquals("Binder", advice.methodLabel)
            assertFalse(advice.needsUsbDebugWarning)
            assertTrue(advice.heroSummary.contains("Binder · UID $uid"))
            assertFalse(advice.heroSummary.contains("本机可断网使用"))
            assertEquals("运行中", advice.tileRunningSubtitle)
        }
    }

    @Test
    fun tileSubtitleFormatsRunningAndIdleStates() {
        assertEquals(
            "运行中（勿关无线调试）",
            formatShizukuTileSubtitle(shizukuRunning = true, shizukuUid = 2000, usbDebugEnabled = false)
        )
        assertEquals(
            "运行中",
            formatShizukuTileSubtitle(shizukuRunning = true, shizukuUid = 2000, usbDebugEnabled = true)
        )
        assertEquals(
            "运行中",
            formatShizukuTileSubtitle(shizukuRunning = true, shizukuUid = 0, usbDebugEnabled = false)
        )
        assertEquals(
            "通过无线调试启动",
            formatShizukuTileSubtitle(shizukuRunning = false, shizukuUid = -1, usbDebugEnabled = false)
        )
        assertEquals(
            "自定义提示",
            formatShizukuTileSubtitle(
                shizukuRunning = false,
                shizukuUid = -1,
                usbDebugEnabled = false,
                idleMessage = "自定义提示"
            )
        )
    }

    @Test
    fun wirelessActivationMessageMatchesUsbDebugFlag() {
        val onMsg = wirelessActivationSuccessMessage(true)
        val offMsg = wirelessActivationSuccessMessage(false)
        assertTrue(onMsg.contains("已开启 USB 调试"))
        assertFalse(offMsg.contains("本机可断网使用"))
        assertTrue(offMsg.contains("未开启「USB 调试」"))
    }
}
