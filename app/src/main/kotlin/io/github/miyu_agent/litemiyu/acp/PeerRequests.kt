package io.github.miyu_agent.litemiyu.acp

import org.json.JSONArray
import org.json.JSONObject

/**
 * 核心发来、等应用回答的请求。三种都是 [AcpEvent]，照到达的先后出现在事件流里。
 *
 * 每个只能回一次；回答的函数交回 true 表示发出去了。核心用 `$/cancel_request` 收回了的（取消、关会话、确认到点没人答），
 * [withdrawn] 变真、事件流里另有一条 [AcpEvent.RequestWithdrawn]，这时再回什么都不发（交回 false）。
 *
 * 上层必须回答：核心在会话线程上等着，不回答这一轮就停在那里（权限确认等到配置的 permission.confirm.timeout，默认 300 秒，
 * 到点替人拒；提问不限时）。
 */
sealed class PeerRequest(internal val incoming: IncomingRequest) : AcpEvent {
    /** 核心起的编号，和 [AcpEvent.RequestWithdrawn.requestId] 对得上。 */
    val requestId: Any get() = incoming.id
    val method: String get() = incoming.method
    val withdrawn: Boolean get() = incoming.withdrawn

    /** 回一个 JSON-RPC 错误（不想回答、读不懂时）。核心对权限确认、提问回的错误都照「拒绝」「没答」办。 */
    suspend fun fail(code: Int, message: String): Boolean = incoming.fail(code, message)
}

/**
 * session/request_permission：一步操作要人确认。[toolCall] 说的是哪一步（核心给 toolCallId、status pending、
 * rawInput `{command, title, hazard}`）；[options] 核心给两个：allow_once「允许这一次」、reject（种类 reject_once）「拒绝」。
 * 核心只认 optionId 是 `allow_once` 的选择为允许，别的一律算拒绝。
 */
class PermissionRequest internal constructor(
    incoming: IncomingRequest,
    val sessionId: String,
    val toolCall: SessionUpdate.ToolCallUpdate,
    val options: List<PermissionOption>,
    val raw: JSONObject,
) : PeerRequest(incoming) {
    /** 选了 [optionId]。 */
    suspend fun select(optionId: String): Boolean = incoming.respond(
        JSONObject().put("outcome", JSONObject().put("outcome", "selected").put("optionId", optionId)),
    )

    /** 这一轮已经取消了，不选（规范：应用发了 session/cancel 以后，对还开着的确认回 cancelled）。 */
    suspend fun cancelled(): Boolean = incoming.respond(
        JSONObject().put("outcome", JSONObject().put("outcome", "cancelled")),
    )

    override fun toString(): String =
        "PermissionRequest(id=$requestId, sessionId=$sessionId, toolCallId=${toolCall.toolCallId}, options=$options)"
}

data class PermissionOption(val optionId: String, val name: String, val kind: PermissionOptionKind)

/**
 * elicitation/create（form 一种）：模型用 ask_user 问人，核心把题目转成一张平的表单。第 N 道题是 `qN`；有选项的题另有
 * `qN_other` 给人自己写。只有应用握手时声明了 `elicitation.form` 核心才发。
 */
class ElicitationRequest internal constructor(
    incoming: IncomingRequest,
    val sessionId: String?,
    val toolCallId: String?,
    val message: String,
    val fields: List<FormField>,
    val required: List<String>,
    val raw: JSONObject,
) : PeerRequest(incoming) {
    /**
     * 交上填好的表单。[content] 的值：没有选项的题、`qN_other` 是字符串，单选是选项的字，多选是字的列表。
     * 没填的题不放进去。
     */
    suspend fun accept(content: Map<String, Any>): Boolean {
        val o = JSONObject()
        for ((k, v) in content) o.put(k, if (v is List<*>) JSONArray(v) else v)
        return incoming.respond(JSONObject().put("action", "accept").put("content", o))
    }

    /** 不答。 */
    suspend fun decline(): Boolean = incoming.respond(JSONObject().put("action", "decline"))

    /** 关掉。 */
    suspend fun cancel(): Boolean = incoming.respond(JSONObject().put("action", "cancel"))

    override fun toString(): String =
        "ElicitationRequest(id=$requestId, sessionId=$sessionId, fields=${fields.map { it.name }})"
}

/**
 * 表单里的一格。[type] 是 JSON Schema 的类型：`string`（[choices] 有的是单选），`array`（多选，[choices] 是能选的字）；
 * 别的类型照规范也可能出现，核心不发。
 */
data class FormField(
    val name: String,
    val type: String?,
    val title: String?,
    val description: String?,
    val choices: List<String>?,
    val raw: JSONObject,
)

/** 认不得的请求（核心现在只发上面两种）。上层要回答，一般回 [RpcException.METHOD_NOT_FOUND]。 */
class UnknownRequest internal constructor(incoming: IncomingRequest, val params: Any?) : PeerRequest(incoming) {
    suspend fun respond(result: Any?): Boolean = incoming.respond(result)

    override fun toString(): String = "UnknownRequest(id=$requestId, method=$method)"
}

/** 把核心发来的请求读成有类型的；读不懂的交 [UnknownRequest]，不丢。 */
internal fun typedRequest(r: IncomingRequest): PeerRequest {
    val params = r.params as? JSONObject ?: return UnknownRequest(r, r.params)
    return try {
        when (r.method) {
            "session/request_permission" -> PermissionRequest(
                r,
                need(params.str("sessionId"), "sessionId"),
                parseToolCallUpdate(need(params.obj("toolCall"), "toolCall")),
                need(params.arr("options"), "options").objects().mapNotNull { o ->
                    val id = o.str("optionId") ?: return@mapNotNull null
                    PermissionOption(id, o.str("name") ?: id, PermissionOptionKind(o.str("kind") ?: ""))
                },
                params,
            )
            "elicitation/create" -> elicitation(r, params) ?: UnknownRequest(r, params)
            else -> UnknownRequest(r, params)
        }
    } catch (_: Malformed) {
        UnknownRequest(r, params)
    }
}

private fun elicitation(r: IncomingRequest, params: JSONObject): ElicitationRequest? {
    if (params.str("mode") != "form") return null
    val schema = params.obj("requestedSchema") ?: return null
    val properties = schema.obj("properties") ?: JSONObject()
    val fields = properties.keys().asSequence().toList().mapNotNull { name ->
        val f = properties.obj(name) ?: return@mapNotNull null
        val type = f.str("type")
        val choices = when (type) {
            "array" -> f.obj("items")?.arr("enum")?.strings()
            else -> f.arr("enum")?.strings()
        }
        FormField(name, type, f.str("title"), f.str("description"), choices, f)
    }.sortedWith(compareBy({ fieldOrder(it.name).first }, { fieldOrder(it.name).second }, { it.name }))
    return ElicitationRequest(
        r,
        params.str("sessionId"),
        params.str("toolCallId"),
        params.str("message").orEmpty(),
        fields,
        schema.arr("required")?.strings().orEmpty(),
        params,
    )
}

/**
 * JSON 对象的键没有先后（org.json 两种实现给的顺序也不一样），照核心的命名排回题目的先后：q1、q1_other、q2……
 * 不是这种名字的排在后面。
 */
private fun fieldOrder(name: String): Pair<Int, Int> {
    val m = Regex("^q(\\d+)(_other)?$").matchEntire(name) ?: return Int.MAX_VALUE to 0
    return (m.groupValues[1].toIntOrNull() ?: Int.MAX_VALUE) to (if (m.groupValues[2].isEmpty()) 0 else 1)
}
