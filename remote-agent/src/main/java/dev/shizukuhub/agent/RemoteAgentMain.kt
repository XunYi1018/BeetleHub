package dev.shizukuhub.agent

import dev.shizukuhub.privileged.AgentCodec
import dev.shizukuhub.privileged.AgentMethods
import dev.shizukuhub.privileged.AgentRequest
import dev.shizukuhub.privileged.AgentResponse
import dev.shizukuhub.privileged.ApkInstallRequest
import dev.shizukuhub.privileged.AppOpMode
import dev.shizukuhub.privileged.HiddenApiPrivilegedOps
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.io.PrintStream

/**
 * 远端设备按需拉起的微型代理进程入口：
 * CLASSPATH=/data/local/tmp/shizuku_hub_agent.dex app_process / dev.shizukuhub.agent.RemoteAgentMain
 * 通过 stdin/stdout JSON-Line 与宿主机 RemoteAdbBackend 通信，EOF 或 shutdown 后立即退出。
 */
object RemoteAgentMain {

    private const val PROTOCOL_PREFIX = "@@SHUB@@"
    private const val SELF_DEX_PATH = "/data/local/tmp/shizuku_hub_agent.dex"

    @JvmStatic
    fun main(args: Array<String>) {
        // 尽力在进程正常/收到终止信号退出时清理临时 dex
        Runtime.getRuntime().addShutdownHook(Thread {
            runCatching { File(SELF_DEX_PATH).delete() }
        })

        val out: PrintStream = System.out
        val ops = HiddenApiPrivilegedOps()
        val reader = BufferedReader(InputStreamReader(System.`in`, Charsets.UTF_8))

        while (true) {
            val line = reader.readLine() ?: break
            val trimmed = line.trim()
            if (trimmed.isEmpty()) continue

            val resp = try {
                val req = AgentCodec.decodeRequest(trimmed)
                if (req.method == AgentMethods.SHUTDOWN) {
                    writeResponse(out, AgentResponse(req.id, true, AgentCodec.gson.toJsonTree("bye")))
                    break
                }
                dispatch(ops, req)
            } catch (t: Throwable) {
                AgentResponse(-1L, false, error = "${t.javaClass.simpleName}: ${t.message}")
            }
            writeResponse(out, resp)
        }
    }

    private fun writeResponse(out: PrintStream, response: AgentResponse) {
        out.println(PROTOCOL_PREFIX + AgentCodec.encodeResponse(response))
        out.flush()
    }

    private fun dispatch(ops: HiddenApiPrivilegedOps, req: AgentRequest): AgentResponse {
        val p = req.params
        val result: Any? = when (req.method) {
            AgentMethods.PING -> mapOf("status" to "ok", "uid" to android.os.Process.myUid())
            AgentMethods.LIST_APPS -> ops.listApps(
                includeSystem = p["includeSystem"]?.asBoolean ?: true,
                userId = p["userId"]?.asInt ?: 0
            )
            AgentMethods.GET_APP_DETAIL -> ops.getAppDetail(
                packageName = p["packageName"]?.asString ?: error("missing packageName"),
                userId = p["userId"]?.asInt ?: 0
            )
            AgentMethods.SET_COMPONENT_ENABLED -> ops.setComponentEnabled(
                packageName = p["packageName"]?.asString ?: error("missing packageName"),
                componentName = p["componentName"]?.asString ?: error("missing componentName"),
                enabled = p["enabled"]?.asBoolean ?: error("missing enabled"),
                userId = p["userId"]?.asInt ?: 0
            )
            AgentMethods.SET_APP_OP_MODE -> ops.setAppOpMode(
                packageName = p["packageName"]?.asString ?: error("missing packageName"),
                uid = p["uid"]?.asInt ?: -1,
                opName = p["opName"]?.asString ?: error("missing opName"),
                mode = AppOpMode.fromName(p["mode"]?.asString ?: "default")
            )
            AgentMethods.SET_APP_ENABLED -> ops.setAppEnabled(
                packageName = p["packageName"]?.asString ?: error("missing packageName"),
                enabled = p["enabled"]?.asBoolean ?: error("missing enabled"),
                userId = p["userId"]?.asInt ?: 0
            )
            AgentMethods.UNINSTALL -> ops.uninstall(
                packageName = p["packageName"]?.asString ?: error("missing packageName"),
                keepData = p["keepData"]?.asBoolean ?: false,
                userId = p["userId"]?.asInt ?: 0
            )
            AgentMethods.FORCE_STOP -> ops.forceStop(
                packageName = p["packageName"]?.asString ?: error("missing packageName"),
                userId = p["userId"]?.asInt ?: 0
            )
            AgentMethods.CLEAR_DATA -> ops.clearData(
                packageName = p["packageName"]?.asString ?: error("missing packageName"),
                userId = p["userId"]?.asInt ?: 0
            )
            AgentMethods.INSTALL_APKS -> {
                val reqElement = p["request"]?.takeUnless { it.isJsonNull } ?: error("missing request")
                val request = AgentCodec.gson.fromJson(reqElement, ApkInstallRequest::class.java)
                    ?: error("invalid request")
                @Suppress("SENSELESS_COMPARISON")
                if (request.paths == null) error("missing request.paths")
                ops.installApks(request)
            }
            else -> error("Unknown method: ${req.method}")
        }
        return AgentResponse(req.id, true, AgentCodec.gson.toJsonTree(result))
    }
}
