package dev.shizukuhub.backend

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.Closeable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

class DeviceManagerTest {

    private class FakeBackend : Closeable {
        val closed = AtomicBoolean(false)
        val closeCount = AtomicInteger(0)

        override fun close() {
            closed.set(true)
            closeCount.incrementAndGet()
        }
    }

    @Test
    fun backendRegistry_putAndCloseReplaced_closesOldInstance() {
        val registry = BackendRegistry<FakeBackend>()
        val first = FakeBackend()
        val second = FakeBackend()

        registry.putAndCloseReplaced("dev-1", first)
        registry.putAndCloseReplaced("dev-1", second)

        assertTrue(first.closed.get())
        assertEquals(1, first.closeCount.get())
        assertEquals(second, registry.get("dev-1"))
        assertEquals(1, registry.size())
    }

    @Test
    fun backendRegistry_concurrentOperations_areThreadSafeAndCloseAll() {
        val registry = BackendRegistry<FakeBackend>()
        val allCreated = java.util.Collections.synchronizedList(mutableListOf<FakeBackend>())
        val pool = Executors.newFixedThreadPool(8)
        val startLatch = CountDownLatch(1)
        val doneLatch = CountDownLatch(8)

        repeat(8) { worker ->
            pool.submit {
                try {
                    startLatch.await()
                    repeat(200) { i ->
                        val id = "dev-${i % 10}"
                        val b = FakeBackend()
                        allCreated += b
                        registry.putAndCloseReplaced(id, b)
                        if ((i + worker) % 5 == 0) {
                            registry.remove(id)?.close()
                        }
                    }
                } finally {
                    doneLatch.countDown()
                }
            }
        }

        startLatch.countDown()
        assertTrue(doneLatch.await(10, TimeUnit.SECONDS))
        pool.shutdownNow()

        registry.drainAll().forEach { it.close() }
        assertEquals(0, registry.size())
        assertTrue("Every created backend should be closed once drained", allCreated.all { it.closed.get() })
    }

    @Test
    fun readStreamBounded_truncatesOversizedOutput() {
        val big = "A".repeat(2048).toByteArray(Charsets.UTF_8)
        val result = readStreamBounded(ByteArrayInputStream(big), maxBytes = 128)
        assertTrue(result.contains("已截断"))
        assertTrue(result.length < 256)
    }

    @Test
    fun formatBackendError_prefersCauseMessage() {
        val wrapped = java.lang.reflect.InvocationTargetException(IllegalStateException("binder dead"))
        assertEquals("错误：binder dead", formatBackendError(wrapped))
    }
}
