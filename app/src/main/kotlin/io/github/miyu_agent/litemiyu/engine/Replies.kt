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
internal class Replies(
    private val scope: CoroutineScope,
    private val log: (String) -> Unit,
    /** ask_user 那一步（照编号找）的参数里的题：表单只有选项的字，说明、文字画照它补。 */
    private val asked: (String) -> List<AskedQuestion>? = { null },
    private val clock: () -> Long = System::currentTimeMillis,
    /** 人取消了还开着的提问（停止这一轮）：ask_user 那一步的编号，正文里记「提问已取消」。 */
    private val cancelledAsk: (String) -> Unit = {},
) {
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
                val spec = event.toolCallId?.let(asked)
                _pending.value += Pending.Question(event.requestId, event.message, AskQuestions.fromForm(event.fields, spec), event.toolCallId)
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
        // 先记下（回答以前）：核心收到 cancel 会把这一问交成「每道都没答」，记录里照「取消了」写
        for (r in all) (r as? ElicitationRequest)?.toolCallId?.let(cancelledAsk)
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
        val key = open.keys.firstOrNull { sameId(it, id) }
        _pending.value = _pending.value.filterNot { sameId(it.id, key ?: id) }
        return key?.let { open.remove(it) }
    }

    /** 只给 debug 包的入口用：摆一个等人回答的（核心没问，答了只收起、不发给核心）。 */
    internal fun show(p: Pending) {
        _pending.value += p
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
            clock(),
        )
    }
}
