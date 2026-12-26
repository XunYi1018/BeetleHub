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
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import moe.shizuku.manager.HubPrefs
import moe.shizuku.manager.adb.AdbKey
import moe.shizuku.manager.adb.PreferenceAdbKeyStore
import java.io.ByteArrayInputStream
import java.io.File
import java.util.concurrent.atomic.AtomicLong

private const val TAG = "RemoteAdbBackend"
private const val REMOTE_AGENT_PATH = "/data/local/tmp/shizuku_hub_agent.dex"
private const val PROTOCOL_PREFIX = "@@SHUB@@"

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

    private var connection: AdbConnection? = null
    private val shellFallback = ShellFallbackPrivilegedOps { cmd -> exec(cmd) }
    private val remoteAgentOps: RemoteDexPrivilegedOps by lazy {
        RemoteDexPrivilegedOps(context, { ensureConnected() }, shellFallback)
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
        val key = AdbKey(PreferenceAdbKeyStore(HubPrefs.prefs), "beetlehub")
        val transport = TcpAdbTransport(host, port)
        val conn = AdbConnection(transport, key, hostForTls = host, portForTls = port)
        conn.connect()
        connection = conn
        return conn
    }

    override fun privilegedOps(): PrivilegedOps = remoteAgentOps

    override fun exec(command: String): String {
        return runCatching {
            ensureConnected().execCommand(command)
        }.getOrElse {
            "错误：${it.message}"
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
        runCatching { connection?.close() }
        connection = null
    }
}

private class RemoteDexPrivilegedOps(
    private val context: Context,
    private val connProvider: () -> AdbConnection,
    private val fallback: ShellFallbackPrivilegedOps
) : PrivilegedOps {

    private val reqId = AtomicLong(1)
    private var agentSession: AdbShellSession? = null
    private var agentFailed = false

    @Synchronized
    private fun ensureAgent(): AdbShellSession? {
        if (agentFailed) return null
        val cur = agentSession
        if (cur != null && cur.isAlive) return cur
        return runCatching {
            val conn = connProvider()
            val dexBytes = context.assets.open("remote_agent.dex").use { it.readBytes() }
            conn.pushFile(REMOTE_AGENT_PATH, ByteArrayInputStream(dexBytes))
            val session = conn.openShellSession()
            session.sendCommand("CLASSPATH=$REMOTE_AGENT_PATH app_process / dev.shizukuhub.agent.RemoteAgentMain")
            agentSession = session
            session
        }.onFailure {
            Log.w(TAG, "remote_agent.dex unavailable, falling back to pure shell: ${it.message}")
            agentFailed = true
        }.getOrNull()
    }

    @Synchronized
    private fun callAgent(method: String, params: Map<String, com.google.gson.JsonElement> = emptyMap()): AgentResponse? {
        val session = ensureAgent() ?: return null
        val id = reqId.getAndIncrement()
        return runCatching {
            val encoded = AgentCodec.encodeRequest(AgentRequest(id, method, params))
            session.sendCommand(encoded)
            val deadline = System.currentTimeMillis() + 15_000L
            val buf = StringBuilder()
            while (System.currentTimeMillis() < deadline) {
                val respLine = readNextLineWithPrefix(buf, session)
                if (respLine != null) {
                    return AgentCodec.decodeResponse(respLine)
                }
            }
            null
        }.onFailure {
            Log.w(TAG, "callAgent($method) failed: ${it.message}")
            agentFailed = true
        }.getOrNull()
    }

    private fun readNextLineWithPrefix(buf: StringBuilder, session: AdbShellSession): String? {
        // 同步轮询避免侵入 UI 线程
        val lineRef = kotlinx.coroutines.runBlocking {
            kotlinx.coroutines.withTimeoutOrNull(10_000L) {
                while (true) {
                    val chunk = session.readOutput() ?: return@withTimeoutOrNull null
                    buf.append(chunk)
                    while (true) {
                        val nl = buf.indexOf('\n')
                        if (nl < 0) break
                        val line = buf.substring(0, nl).trim()
                        buf.delete(0, nl + 1)
                        if (line.startsWith(PROTOCOL_PREFIX)) {
                            return@withTimeoutOrNull line.removePrefix(PROTOCOL_PREFIX)
                        }
                    }
                }
                @Suppress("UNREACHABLE_CODE")
                null
            }
        }
        return lineRef
    }

    fun shutdownAndClean() {
        runCatching {
            agentSession?.sendCommand(AgentCodec.encodeRequest(AgentRequest(0, AgentMethods.SHUTDOWN)))
            agentSession?.close()
        }
        agentSession = null
        runCatching {
            connProvider().execCommand("rm -f $REMOTE_AGENT_PATH", timeoutMs = 5_000L)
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
