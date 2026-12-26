package dev.shizukuhub.privileged

import com.google.gson.Gson
import com.google.gson.JsonElement
import com.google.gson.reflect.TypeToken

data class AgentRequest(
    val id: Long,
    val method: String,
    val params: Map<String, JsonElement> = emptyMap()
)

data class AgentResponse(
    val id: Long,
    val ok: Boolean,
    val data: JsonElement? = null,
    val error: String? = null
)

object AgentCodec {
    val gson: Gson = Gson()

    fun encodeRequest(req: AgentRequest): String = gson.toJson(req)

    fun decodeRequest(line: String): AgentRequest = gson.fromJson(line, AgentRequest::class.java)

    fun encodeResponse(resp: AgentResponse): String = gson.toJson(resp)

    fun decodeResponse(line: String): AgentResponse = gson.fromJson(line, AgentResponse::class.java)

    fun paramsOf(vararg pairs: Pair<String, Any?>): Map<String, JsonElement> =
        pairs.associate { (k, v) -> k to gson.toJsonTree(v) }

    inline fun <reified T> decodeData(resp: AgentResponse): T {
        val type = object : TypeToken<T>() {}.type
        return gson.fromJson(resp.data, type)
    }
}

object AgentMethods {
    const val PING = "ping"
    const val LIST_APPS = "listApps"
    const val GET_APP_DETAIL = "getAppDetail"
    const val SET_COMPONENT_ENABLED = "setComponentEnabled"
    const val SET_APP_OP_MODE = "setAppOpMode"
    const val SET_APP_ENABLED = "setAppEnabled"
    const val UNINSTALL = "uninstall"
    const val FORCE_STOP = "forceStop"
    const val CLEAR_DATA = "clearData"
    const val INSTALL_APKS = "installApks"
    const val SHUTDOWN = "shutdown"
}
