package moe.shizuku.manager.starter

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class ActivationTest {
    @Test fun alreadyRunningSkipsStarter() = runBlocking {
        assertTrue(launchAndVerify({ true }, { fail("重复启动") }))
    }

    @Test fun commandSuccessAloneIsNotReady() = runBlocking {
        var launches = 0
        assertFalse(launchAndVerify({ false }, { launches++ }, 3) {})
        assertEquals(1, launches)
    }

    @Test fun stopsPollingWhenBinderArrives() = runBlocking {
        var ticks = 0
        assertTrue(launchAndVerify({ ticks == 2 }, {}, 10) { ticks++ })
        assertEquals(2, ticks)
    }
}
