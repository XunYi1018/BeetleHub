package dev.shizukuhub.backend

import dev.shizukuhub.privileged.AgentCodec
import dev.shizukuhub.privileged.AgentMethods
import dev.shizukuhub.privileged.AgentResponse
import dev.shizukuhub.privileged.ApkInstallRequest
import dev.shizukuhub.privileged.AppDetail
import dev.shizukuhub.privileged.AppOpMode
import dev.shizukuhub.privileged.AppSummary
import dev.shizukuhub.privileged.OpResult
import dev.shizukuhub.privileged.PrivilegedOps
import kotlinx.coroutines.channels.Channel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

class RemoteDexPrivilegedOpsTest {

    private class FakeSession(
        private val onSend: (String, FakeSession) -> Unit = { _, _ -> }
    ) : RemoteAgentSession {
        val incoming = Channel<String>(Channel.UNLIMITED)
        val sentCommands = mutableListOf<String>()
        val closed = AtomicBoolean(false)

        override val isAlive: Boolean get() = !closed.get()

        override fun sendCommand(command: String) {
            sentCommands += command
            onSend(command, this)
        }

        override suspend fun readOutput(): String? = incoming.receiveCatching().getOrNull()

        override fun close() {
            closed.set(true)
            incoming.close()
        }
    }

    private class RecordingFallback(
        val forceStopResult: OpResult = OpResult(true, "fallback-stop")
    ) : PrivilegedOps {
        val listAppsCalls = AtomicInteger(0)
        val forceStopCalls = AtomicInteger(0)

        override fun listApps(includeSystem: Boolean, userId: Int): List<AppSummary> {
            listAppsCalls.incrementAndGet()
            return listOf(AppSummary("com.fallback.app", "Fallback", "1.0", 1L, 10001, false, true, ""))
        }

        override fun getAppDetail(packageName: String, userId: Int): AppDetail? = null
        override fun setComponentEnabled(packageName: String, componentName: String, enabled: Boolean, userId: Int): OpResult =
            OpResult(true, "fallback")
        override fun setAppOpMode(packageName: String, uid: Int, opName: String, mode: AppOpMode): OpResult =
            OpResult(true, "fallback")
        override fun setAppEnabled(packageName: String, enabled: Boolean, userId: Int): OpResult =
            OpResult(true, "fallback")
        override fun uninstall(packageName: String, keepData: Boolean, userId: Int): OpResult =
            OpResult(true, "fallback")
        override fun forceStop(packageName: String, userId: Int): OpResult {
            forceStopCalls.incrementAndGet()
            return forceStopResult
        }
        override fun clearData(packageName: String, userId: Int): OpResult = OpResult(true, "fallback")
        override fun installApks(request: ApkInstallRequest): OpResult = OpResult(true, "fallback")
    }

    @Test
    fun eof_returnsImmediatelyClosesSessionAndFallsBack() {
        val session = FakeSession { _, s -> s.incoming.close() }
        val fallback = RecordingFallback()
        val bridge = object : AgentTransportBridge {
            override fun isConnected(): Boolean = true
            override fun openAgentSession(): RemoteAgentSession = session
            override fun execCleanup(command: String, timeoutMs: Long) = Unit
        }
        val ops = RemoteDexPrivilegedOps(bridge, fallback, callTimeoutMs = 5_000L)

        val start = System.currentTimeMillis()
        val apps = ops.listApps(includeSystem = true, userId = 0)
        val elapsed = System.currentTimeMillis() - start

        assertTrue("Expected fast return on EOF, took ${elapsed}ms", elapsed < 1_000L)
        assertTrue("Session must be closed on EOF", session.closed.get())
        assertEquals(1, fallback.listAppsCalls.get())
        assertEquals("com.fallback.app", apps.single().packageName)
    }

    @Test
    fun outOfOrderStaleResponse_isDiscardedAndMatchingIdReturned() {
        val session = FakeSession { cmd, s ->
            val req = AgentCodec.decodeRequest(cmd)
            if (req.method == AgentMethods.FORCE_STOP) {
                val stale = AgentResponse(999L, true, AgentCodec.gson.toJsonTree(OpResult(false, "stale-wrong-id")))
                val expected = AgentResponse(req.id, true, AgentCodec.gson.toJsonTree(OpResult(true, "agent-ok")))
                s.incoming.trySend("@@SHUB@@${AgentCodec.encodeResponse(stale)}\n@@SHUB@@${AgentCodec.encodeResponse(expected)}\n")
            }
        }
        val fallback = RecordingFallback()
        val bridge = object : AgentTransportBridge {
            override fun isConnected(): Boolean = true
            override fun openAgentSession(): RemoteAgentSession = session
            override fun execCleanup(command: String, timeoutMs: Long) = Unit
        }
        val ops = RemoteDexPrivilegedOps(bridge, fallback, callTimeoutMs = 3_000L)

        val res = ops.forceStop("com.example.demo", userId = 0)

        assertTrue(res.success)
        assertEquals("agent-ok", res.message)
        assertEquals(0, fallback.forceStopCalls.get())
    }

    @Test
    fun shutdownAndClean_whenDisconnected_doesNotReconnectOrExecCleanup() {
        val openCalls = AtomicInteger(0)
        val cleanupCalls = AtomicInteger(0)
        val bridge = object : AgentTransportBridge {
            override fun isConnected(): Boolean = false
            override fun openAgentSession(): RemoteAgentSession {
                openCalls.incrementAndGet()
                return FakeSession()
            }
            override fun execCleanup(command: String, timeoutMs: Long) {
                cleanupCalls.incrementAndGet()
            }
        }
        val ops = RemoteDexPrivilegedOps(bridge, RecordingFallback())

        ops.shutdownAndClean()

        assertEquals(0, openCalls.get())
        assertEquals(0, cleanupCalls.get())
    }

    @Test
    fun shutdownAndClean_whenConnected_sendsShutdownClosesSessionAndRemovesDex() {
        val session = FakeSession()
        val cleanupCommands = mutableListOf<String>()
        val bridge = object : AgentTransportBridge {
            override fun isConnected(): Boolean = true
            override fun openAgentSession(): RemoteAgentSession = session
            override fun execCleanup(command: String, timeoutMs: Long) {
                cleanupCommands += command
            }
        }
        val ops = RemoteDexPrivilegedOps(bridge, RecordingFallback())

        // 触发一次调用建立 session（直接走 EOF 快速结束前先用正常响应）
        session.incoming.trySend("@@SHUB@@${AgentCodec.encodeResponse(AgentResponse(1L, true, AgentCodec.gson.toJsonTree(OpResult(true, "ok"))))}\n")
        ops.forceStop("com.example.a", 0)
        ops.shutdownAndClean()

        assertTrue(session.closed.get())
        assertTrue(session.sentCommands.any { it.contains(AgentMethods.SHUTDOWN) })
        assertTrue(cleanupCommands.any { it.contains("rm -f /data/local/tmp/shizuku_hub_agent.dex") })
    }
    @Test(timeout = 4000)
    fun reviewLostReply() {
        val attempts = AtomicInteger()
        val session = FakeSession { _, s -> attempts.incrementAndGet(); s.incoming.close() }
        val bridge = object : AgentTransportBridge {
            override fun isConnected() = true
            override fun openAgentSession(): RemoteAgentSession = session
            override fun execCleanup(command: String, timeoutMs: Long) = Unit
        }
        val fallback = object : PrivilegedOps by RecordingFallback() {
            override fun clearData(packageName: String, userId: Int): OpResult {
                attempts.incrementAndGet()
                return OpResult(true, "simulated")
            }
        }
        val ops = RemoteDexPrivilegedOps(bridge, fallback, callTimeoutMs = 500)
        ops.clearData("test.fake",0)
        assertEquals("simulated actions after dropped reply",1,attempts.get())
    }
}
