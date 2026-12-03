package io.github.miyu_agent.litemiyu.engine

import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// Engine 里排队的那几个方法（docs/02 第七节第 4 条）：立即发送、撤回、一轮结束后接着发。和 Engine.kt 是一个东西，只是分开放
// （Engine.kt 不超过 400 行）；线程的规矩同 Engine：状态只在 scope 的那一条线程上改。

/** 「立即发送」：有一轮在跑就停下它，结束以后发排着的；没在跑（队停着）就马上发最前面那条。 */
fun Engine.sendNow() {
    scope.launch {
        val id = session.sessionId ?: return@launch
        if (queues.of(id).isEmpty) return@launch
        if (!session.running) return@launch drain()
        val c = client ?: return@launch
        sendNowAfterCancel = true
        replies.cancelAll()
        runCatching { c.cancel(id) }.onFailure { log("cancel failed: $it") }
    }
}

/** 撤回排着的 [id]：交回它的字（放回输入框）；已经发出去了的交回 null。 */
suspend fun Engine.withdraw(id: Long): String? = withContext(dispatcher) {
    val sid = session.sessionId ?: return@withContext null
    queues.withdraw(sid, id)?.text.also { showQueue() }
}

/** 发排着的最前面那条（空闲、会话开着、核心在的时候）。 */
internal suspend fun Engine.drain() {
    val id = session.sessionId ?: return
    if (session.running || session.status != SessionStatus.Open || client == null || disconnected) return
    val next = queues.take(id) ?: return
    showQueue()
    startTurn(next.text)
}

/** 当前会话的队交给页面。 */
internal fun Engine.showQueue() {
    _queue.value = queues.of(session.sessionId)
}

/**
 * 一轮结束以后排着的话：好好结束的（做完、到了步数上限）接着发下一条；点过「立即发送」的也发；出错、被停下的不自动发，
 * 留在队里停着（[Hold]），等人再点发送或者撤回。
 */
internal fun Engine.afterTurn(outcome: TurnOutcome) {
    val id = session.sessionId ?: return
    val now = sendNowAfterCancel
    sendNowAfterCancel = false
    when {
        now || outcome == TurnOutcome.Done || outcome == TurnOutcome.StepLimit -> scope.launch { drain() }
        outcome is TurnOutcome.Failed -> queues.hold(id, Hold.FAILED)
        outcome == TurnOutcome.Cancelled -> queues.hold(id, Hold.STOPPED)
        else -> queues.hold(id, Hold.CORE_EXITED)
    }
    showQueue()
}
