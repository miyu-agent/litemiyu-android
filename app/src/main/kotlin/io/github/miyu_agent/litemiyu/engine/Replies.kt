package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.acp.AcpEvent
import io.github.miyu_agent.litemiyu.acp.ElicitationRequest
import io.github.miyu_agent.litemiyu.acp.PermissionOptionKind
import io.github.miyu_agent.litemiyu.acp.PermissionRequest
import io.github.miyu_agent.litemiyu.acp.RpcException
import io.github.miyu_agent.litemiyu.acp.UnknownRequest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * 核心问应用的请求（确认、提问）：记下原来的请求，交给页面一份 [Pending]，页面回答了再照原来的请求回核心。
 * 只在 Engine 的线程上调。
 */
internal class Replies(private val scope: CoroutineScope, private val log: (String) -> Unit) {
    private val open = LinkedHashMap<Any, AcpEvent>()
    private val _pending = MutableStateFlow<List<Pending>>(emptyList())
    val pending: StateFlow<List<Pending>> = _pending.asStateFlow()

    fun arrived(event: AcpEvent) {
        when (event) {
            is PermissionRequest -> {
                open[event.requestId] = event
                _pending.value += permission(event)
            }
            is ElicitationRequest -> {
                open[event.requestId] = event
                _pending.value += Pending.Question(event.requestId, event.message, Pending.Ask.fromForm(event.fields))
            }
            is UnknownRequest -> scope.launch {
                event.fail(RpcException.METHOD_NOT_FOUND, "method not supported: ${event.method}")
            }
            else -> log("unexpected event $event")
        }
    }

    fun answerPermission(id: Any, optionId: String?) = scope.launch {
        val r = take(id) as? PermissionRequest ?: return@launch
        val reject = r.options.firstOrNull {
            it.kind == PermissionOptionKind.REJECT_ONCE || it.kind == PermissionOptionKind.REJECT_ALWAYS
        }
        when {
            optionId != null -> r.select(optionId)
            reject != null -> r.select(reject.optionId)
            else -> r.cancelled()
        }
    }

    fun answerQuestion(id: Any, content: Map<String, Any>?) = scope.launch {
        val r = take(id) as? ElicitationRequest ?: return@launch
        if (content == null) r.decline() else r.accept(content)
    }

    /** 这一轮取消了：还开着的确认回 cancelled，提问回 cancel（规范）。 */
    suspend fun cancelAll() {
        val all = open.values.toList()
        clear()
        for (r in all) {
            when (r) {
                is PermissionRequest -> r.cancelled()
                is ElicitationRequest -> r.cancel()
                else -> Unit
            }
        }
    }

    /** 核心收回了它的请求（到点替人拒了、取消了）。 */
    fun withdrawn(id: Any?) {
        if (id == null) return
        val key = open.keys.firstOrNull { sameId(it, id) } ?: return
        take(key)
    }

    fun clear() {
        open.clear()
        _pending.value = emptyList()
    }

    private fun take(id: Any): AcpEvent? {
        val key = open.keys.firstOrNull { sameId(it, id) } ?: return null
        val r = open.remove(key)
        _pending.value = _pending.value.filterNot { sameId(it.id, key) }
        return r
    }

    /** 编号可能一头是 Int、一头是 Long：按数比。 */
    private fun sameId(a: Any, b: Any): Boolean =
        if (a is Number && b is Number) a.toLong() == b.toLong() else a == b

    private fun permission(r: PermissionRequest): Pending.Permission {
        val input = r.toolCall.rawInput as? JSONObject
        val command = (input?.opt("command") as? String)?.takeIf { it.isNotEmpty() }
        val title = (input?.opt("title") as? String)?.takeIf { it.isNotEmpty() } ?: r.toolCall.title.orEmpty()
        val hazard = (input?.opt("hazard") as? String)?.takeIf { it.isNotEmpty() }
        return Pending.Permission(
            r.requestId,
            title,
            command,
            hazard,
            r.options.map {
                Pending.Choice(
                    it.optionId,
                    it.name,
                    it.kind == PermissionOptionKind.ALLOW_ONCE || it.kind == PermissionOptionKind.ALLOW_ALWAYS,
                )
            },
        )
    }
}
