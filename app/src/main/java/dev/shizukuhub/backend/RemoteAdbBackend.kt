package dev.shizukuhub.backend

import android.content.Context
import android.util.Log
import dev.shizukuhub.adb.AdbConnection
import dev.shizukuhub.adb.AdbShellSession
import dev.shizukuhub.adb.TcpAdbTransport
import dev.shizukuhub.privileged.AgentCodec
import dev.shizukuhub.privileged.AgentMethods
import dev.shizukuhub.privileged.AgentRequest
import dev.shizukuhub.privileged.AgentResponse
import dev.shizukuhub.privileged.ApkInstallRequest
import dev.shizukuhub.privileged.AppDetail
import dev.shizukuhub.privileged.AppOpMode
import dev.shizukuhub.privileged.AppSummary
import dev.shizukuhub.privileged.OpResult
import dev.shizukuhub.privileged.PrivilegedOps
import dev.shizukuhub.privileged.ShellFallbackPrivilegedOps
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import moe.shizuku.manager.HubPrefs
import moe.shizuku.manager.adb.AdbKey
import moe.shizuku.manager.adb.PreferenceAdbKeyStore
import java.io.ByteArrayInputStream
import java.io.Closeable
import java.io.File
import java.util.concurrent.atomic.AtomicLong

private const val TAG = "RemoteAdbBackend"
private const val REMOTE_AGENT_PATH = "/data/local/tmp/shizuku_hub_agent.dex"
private const val PROTOCOL_PREFIX = "@@SHUB@@"
private const val MAX_AGENT_LINE_BUF_CHARS = 2 * 1024 * 1024

internal interface RemoteAgentSession : Closeable {
    val isAlive: Boolean
    fun sendCommand(command: String)
    suspend fun readOutput(): String?
}

internal interface AgentTransportBridge {
    fun isConnected(): Boolean
    fun openAgentSession(): RemoteAgentSession
    fun execCleanup(command: String, timeoutMs: Long)
}

/**
 * 远端 Wi-Fi ADB 后端：
 * - 通过 :adb-core 连接 TCP / TLS 设备；
 * - 进入重度应用管理时按需推送 assets/remote_agent.dex，断开自动清理；
 * - 若远端受限无法拉起 app_process，自动降级为 ShellFallbackPrivilegedOps。
 */
class RemoteAdbBackend(
    private val context: Context,
    override val id: String,
    override val name: String,
    val host: String,
    val port: Int,
    override val kind: BackendKind = BackendKind.REMOTE_WIFI
) : DeviceBackend {

    @Volatile
    private var connection: AdbConnection? = null
    private val shellFallback = ShellFallbackPrivilegedOps { cmd -> exec(cmd) }
    private val remoteAgentOps: RemoteDexPrivilegedOps by lazy {
        RemoteDexPrivilegedOps(
            bridge = object : AgentTransportBridge {
                override fun isConnected(): Boolean = connection?.isConnected == true

                override fun openAgentSession(): RemoteAgentSession {
                    val conn = ensureConnected()
                    val dexBytes = context.assets.open("remote_agent.dex").use { it.readBytes() }
                    conn.pushFile(REMOTE_AGENT_PATH, ByteArrayInputStream(dexBytes))
                    val session = conn.openShellSession()
                    session.sendCommand("CLASSPATH=$REMOTE_AGENT_PATH app_process / dev.shizukuhub.agent.RemoteAgentMain")
                    return object : RemoteAgentSession {
                        override val isAlive: Boolean get() = session.isAlive
                        override fun sendCommand(command: String) = session.sendCommand(command)
                        override suspend fun readOutput(): String? = session.readOutput()
                        override fun close() = session.close()
                    }
                }

                override fun execCleanup(command: String, timeoutMs: Long) {
                    // 严格禁止在 close/cleanup 中触发 ensureConnected() 反向建连
                    val cur = connection ?: return
                    if (cur.isConnected) {
                        cur.execCommand(command, timeoutMs = timeoutMs)
                    }
                }
            },
            fallback = shellFallback
        )
    }

    override val isConnected: Boolean
        get() = connection?.isConnected == true

    fun connect() {
        ensureConnected()
    }

    @Synchronized
    private fun ensureConnected(): AdbConnection {
        val current = connection
        if (current != null && current.isConnected) return current
        runCatching { current?.close() }
        connection = null
        val key = AdbKey(PreferenceAdbKeyStore(HubPrefs.prefs), "beetlehub")
        val transport = TcpAdbTransport(host, port)
        val conn = AdbConnection(transport, key, hostForTls = host, portForTls = port)
        try {
            conn.connect()
        } catch (e: Throwable) {
            runCatching { conn.close() }
            throw e
        }
        connection = conn
        return conn
    }

    override fun privilegedOps(): PrivilegedOps = remoteAgentOps

    override fun exec(command: String): String {
        return runCatching {
            ensureConnected().execCommand(command)
        }.getOrElse {
            formatBackendError(it)
        }
    }

    override fun openShell(): ShellSessionHandle {
        val session: AdbShellSession = ensureConnected().openShellSession()
        return object : ShellSessionHandle {
            override val output: Flow<String> = session.outputChunks.map { it.toString(Charsets.UTF_8) }
            override val isAlive: Boolean get() = session.isAlive
            override fun sendCommand(command: String) = session.sendCommand(command)
            override fun sendCtrlC() = session.sendCtrlC()
            override fun close() = session.close()
        }
    }

    override fun pushBytes(remotePath: String, bytes: ByteArray): Boolean {
        return runCatching {
            ensureConnected().pushFile(remotePath, ByteArrayInputStream(bytes))
            true
        }.onFailure {
            Log.w(TAG, "pushBytes failed: ${it.message}")
        }.getOrDefault(false)
    }

    override fun pushFile(remotePath: String, localFile: File): Boolean {
        if (!localFile.isFile) return false
        return runCatching {
            localFile.inputStream().buffered(64 * 1024).use { input ->
                ensureConnected().pushFile(remotePath, input)
            }
            true
        }.onFailure {
            Log.w(TAG, "pushFile failed: ${it.message}")
        }.getOrDefault(false)
    }

    override fun close() {
        remoteAgentOps.shutdownAndClean()
        val old = synchronized(this) {
            val c = connection
            connection = null
            c
        }
        runCatching { old?.close() }
    }
}

internal class RemoteDexPrivilegedOps(
    private val bridge: AgentTransportBridge,
    private val fallback: PrivilegedOps,
    private val callTimeoutMs: Long = 15_000L
) : PrivilegedOps {

    private sealed interface ReadLineResult {
        data class Line(val payload: String) : ReadLineResult
        data object Eof : ReadLineResult
        data object Timeout : ReadLineResult
    }

    private val lock = Any()
    private val reqId = AtomicLong(1)
    private var agentSession: RemoteAgentSession? = null
    private val lineBuf = StringBuilder()
    private var agentFailed = false

    private fun closeAgentSessionLocked(markFailed: Boolean) {
        runCatching { agentSession?.close() }
        agentSession = null
        lineBuf.clear()
        if (markFailed) agentFailed = true
    }

    private fun ensureAgentLocked(): RemoteAgentSession? {
        if (agentFailed) return null
        val cur = agentSession
        if (cur != null && cur.isAlive) return cur
        if (cur != null) {
            closeAgentSessionLocked(markFailed = false)
        }
        return runCatching {
            val session = bridge.openAgentSession()
            agentSession = session
            session
        }.onFailure {
            Log.w(TAG, "remote_agent.dex unavailable, falling back to pure shell: ${it.message}")
            closeAgentSessionLocked(markFailed = true)
        }.getOrNull()
    }

    private fun callAgent(method: String, params: Map<String, com.google.gson.JsonElement> = emptyMap()): AgentResponse? {
        synchronized(lock) {
            val session = ensureAgentLocked() ?: return null
            val id = reqId.getAndIncrement()
            try {
                val encoded = AgentCodec.encodeRequest(AgentRequest(id, method, params))
                session.sendCommand(encoded)
                val deadline = System.currentTimeMillis() + callTimeoutMs
                while (true) {
                    val remainingMs = deadline - System.currentTimeMillis()
                    if (remainingMs <= 0L) {
                        Log.w(TAG, "callAgent($method) timed out after ${callTimeoutMs}ms")
                        closeAgentSessionLocked(markFailed = true)
                        return null
                    }
                    when (val res = readNextLineWithPrefix(session, remainingMs)) {
                        is ReadLineResult.Line -> {
                            val decoded = runCatching { AgentCodec.decodeResponse(res.payload) }.getOrNull()
                            if (decoded == null) {
                                Log.w(TAG, "callAgent($method) received malformed response")
                                continue
                            }
                            if (decoded.id == id) {
                                return decoded
                            }
                            // 丢弃迟到的旧请求响应，避免跨方法数据错乱
                            Log.w(TAG, "callAgent($method) ignored stale response id=${decoded.id}, expected=$id")
                        }
                        ReadLineResult.Eof -> {
                            Log.w(TAG, "callAgent($method) hit EOF, closing remote agent")
                            closeAgentSessionLocked(markFailed = true)
                            return null
                        }
                        ReadLineResult.Timeout -> {
                            Log.w(TAG, "callAgent($method) read timeout")
                            closeAgentSessionLocked(markFailed = true)
                            return null
                        }
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                Log.w(TAG, "callAgent($method) failed: ${t.message}")
                closeAgentSessionLocked(markFailed = true)
                return null
            }
        }
    }

    private fun readNextLineWithPrefix(session: RemoteAgentSession, timeoutMs: Long): ReadLineResult {
        val buffered = extractNextProtocolLine()
        if (buffered != null) return ReadLineResult.Line(buffered)
        return runBlocking {
            val found = withTimeoutOrNull(timeoutMs) {
                while (true) {
                    val chunk = session.readOutput() ?: return@withTimeoutOrNull ReadLineResult.Eof
                    if (lineBuf.length + chunk.length > MAX_AGENT_LINE_BUF_CHARS) {
                        lineBuf.clear()
                    }
                    lineBuf.append(chunk)
                    val line = extractNextProtocolLine()
                    if (line != null) return@withTimeoutOrNull ReadLineResult.Line(line)
                }
                @Suppress("UNREACHABLE_CODE")
                ReadLineResult.Eof
            }
            found ?: ReadLineResult.Timeout
        }
    }

    private fun extractNextProtocolLine(): String? {
        while (true) {
            val nl = lineBuf.indexOf('\n')
            if (nl < 0) return null
            val line = lineBuf.substring(0, nl).trim()
            lineBuf.delete(0, nl + 1)
            if (line.startsWith(PROTOCOL_PREFIX)) {
                return line.removePrefix(PROTOCOL_PREFIX)
            }
        }
    }

    fun shutdownAndClean() {
        synchronized(lock) {
            val cur = agentSession
            if (cur != null) {
                runCatching {
                    cur.sendCommand(AgentCodec.encodeRequest(AgentRequest(0, AgentMethods.SHUTDOWN)))
                }
                closeAgentSessionLocked(markFailed = false)
            }
            if (bridge.isConnected()) {
                runCatching {
                    bridge.execCleanup("rm -f $REMOTE_AGENT_PATH", timeoutMs = 5_000L)
                }
            }
        }
    }

    override fun listApps(includeSystem: Boolean, userId: Int): List<AppSummary> {
        val resp = callAgent(
            AgentMethods.LIST_APPS,
            AgentCodec.paramsOf("includeSystem" to includeSystem, "userId" to userId)
        )
        return if (resp?.ok == true && resp.data != null) {
            runCatching { AgentCodec.decodeData<List<AppSummary>>(resp) }.getOrElse { fallback.listApps(includeSystem, userId) }
        } else {
            fallback.listApps(includeSystem, userId)
        }
    }

    override fun getAppDetail(packageName: String, userId: Int): AppDetail? {
        val resp = callAgent(
            AgentMethods.GET_APP_DETAIL,
            AgentCodec.paramsOf("packageName" to packageName, "userId" to userId)
        )
        return if (resp?.ok == true && resp.data != null && !resp.data!!.isJsonNull) {
            runCatching { AgentCodec.decodeData<AppDetail>(resp) }.getOrElse { fallback.getAppDetail(packageName, userId) }
        } else {
            fallback.getAppDetail(packageName, userId)
        }
    }

    override fun setComponentEnabled(packageName: String, componentName: String, enabled: Boolean, userId: Int): OpResult {
        val resp = callAgent(
            AgentMethods.SET_COMPONENT_ENABLED,
            AgentCodec.paramsOf("packageName" to packageName, "componentName" to componentName, "enabled" to enabled, "userId" to userId)
        )
        return if (resp?.ok == true && resp.data != null) {
            runCatching { AgentCodec.decodeData<OpResult>(resp) }.getOrElse { fallback.setComponentEnabled(packageName, componentName, enabled, userId) }
        } else {
            fallback.setComponentEnabled(packageName, componentName, enabled, userId)
        }
    }

    override fun setAppOpMode(packageName: String, uid: Int, opName: String, mode: AppOpMode): OpResult {
        val resp = callAgent(
            AgentMethods.SET_APP_OP_MODE,
            AgentCodec.paramsOf("packageName" to packageName, "uid" to uid, "opName" to opName, "mode" to mode.name)
        )
        return if (resp?.ok == true && resp.data != null) {
            runCatching { AgentCodec.decodeData<OpResult>(resp) }.getOrElse { fallback.setAppOpMode(packageName, uid, opName, mode) }
        } else {
            fallback.setAppOpMode(packageName, uid, opName, mode)
        }
    }

    override fun setAppEnabled(packageName: String, enabled: Boolean, userId: Int): OpResult {
        val resp = callAgent(
            AgentMethods.SET_APP_ENABLED,
            AgentCodec.paramsOf("packageName" to packageName, "enabled" to enabled, "userId" to userId)
        )
        return if (resp?.ok == true && resp.data != null) {
            runCatching { AgentCodec.decodeData<OpResult>(resp) }.getOrElse { fallback.setAppEnabled(packageName, enabled, userId) }
        } else {
            fallback.setAppEnabled(packageName, enabled, userId)
        }
    }

    override fun uninstall(packageName: String, keepData: Boolean, userId: Int): OpResult {
        val resp = callAgent(
            AgentMethods.UNINSTALL,
            AgentCodec.paramsOf("packageName" to packageName, "keepData" to keepData, "userId" to userId)
        )
        return if (resp?.ok == true && resp.data != null) {
            runCatching { AgentCodec.decodeData<OpResult>(resp) }.getOrElse { fallback.uninstall(packageName, keepData, userId) }
        } else {
            fallback.uninstall(packageName, keepData, userId)
        }
    }

    override fun forceStop(packageName: String, userId: Int): OpResult {
        val resp = callAgent(
            AgentMethods.FORCE_STOP,
            AgentCodec.paramsOf("packageName" to packageName, "userId" to userId)
        )
        return if (resp?.ok == true && resp.data != null) {
            runCatching { AgentCodec.decodeData<OpResult>(resp) }.getOrElse { fallback.forceStop(packageName, userId) }
        } else {
            fallback.forceStop(packageName, userId)
        }
    }

    override fun clearData(packageName: String, userId: Int): OpResult {
        val resp = callAgent(
            AgentMethods.CLEAR_DATA,
            AgentCodec.paramsOf("packageName" to packageName, "userId" to userId)
        )
        return if (resp?.ok == true && resp.data != null) {
            runCatching { AgentCodec.decodeData<OpResult>(resp) }.getOrElse { fallback.clearData(packageName, userId) }
        } else {
            fallback.clearData(packageName, userId)
        }
    }

    override fun installApks(request: ApkInstallRequest): OpResult {
        val resp = callAgent(
            AgentMethods.INSTALL_APKS,
            AgentCodec.paramsOf("request" to request)
        )
        return if (resp?.ok == true && resp.data != null) {
            runCatching { AgentCodec.decodeData<OpResult>(resp) }.getOrElse { fallback.installApks(request) }
        } else {
            fallback.installApks(request)
        }
    }
}
