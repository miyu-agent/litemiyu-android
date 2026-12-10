package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.acp.AcpEvent
import io.github.miyu_agent.litemiyu.acp.RetryNote
import io.github.miyu_agent.litemiyu.acp.StopReason

// Engine 里核心自己开的一轮（`_litemiyu/session/woke`）和重试的进度（`_litemiyu/session/retry`），docs/01「核心经 ACP 补报的几样」
// 第二、三节。和 Engine.kt 是一个东西，只是分开放；线程的规矩同 Engine。

/**
 * 核心自己开的一轮开始了：在那个会话里另开一轮（前面一行「● 后台命令完成 · 名字 · 用时」），有运行状态行、停止键；结束了照平常的一轮
 * 收尾（脚注、用量、标记、排着的话）。这期间你说的话照应用的规矩排着，这一轮结束以后接着发。不在内存里的会话先收下（[adopt]）。
 */
internal fun Engine.woke(event: AcpEvent.Woke) {
    val chat = chatOf(event.sessionId) ?: adopt(event.sessionId)
    val note = event.note
    if (note.started) {
        // 你说的那一句已经发出去、核心排着它（一次只排一句）时，叫醒的一轮的内容接在那一句后面画；不另开一轮
        if (chat.session.running) return
        // 原因是空的（一轮在跑时当场开的循环，这一轮没有下一次请求、完了接着开一轮答它，docs/01 第三十一节）：你敲的那一句已经在正文里，
        // 不另画打头那一行
        if (note.causes.isEmpty()) chat.transcript.newTurn(wallClock()) else
        chat.transcript.wokeTurn(WokeLines.lines(note.causes), WokeLines.jobs(note.causes), sessions = WokeLines.sessions(note.causes), fulls = WokeLines.fulls(note.causes))
        chat.wokeTurn = note.turn
        chat.spoke = true
        chat.turnOutput = false
        chat.takeBack = false
        // 「未设置模型」（值是空的，docs/01 第三十四节）不当模型名写进旧核心的收尾行
        chat.turnModel = chat.session.model?.currentValue?.takeIf { it.isNotEmpty() }
        chat.session = chat.session.copy(running = true, turnStartedAt = wallClock(), retry = null, restorable = null)
        touch(chat)
        startHeartbeat()
        markChanged()
        if (chat === view) throttle.flushNow()
        return
    }
    if (chat.wokeTurn == null || (note.turn != null && note.turn != chat.wokeTurn)) return
    finishTurn(
        chat,
        when {
            note.stopReason?.wire == "error" -> TurnOutcome.Failed(note.errorMessage.orEmpty(), note.errorClass)
            note.stopReason == StopReason.CANCELLED -> TurnOutcome.Cancelled
            note.stopReason == StopReason.MAX_TURN_REQUESTS -> TurnOutcome.StepLimit
            else -> TurnOutcome.Done
        },
    )
}

/** 重试的进度：要重试了记下第几次、等到什么时候（运行状态行写出来）；又出字了、放弃了就清掉（放弃的一轮照常以出错结束）。 */
internal fun Engine.retried(chat: Chat, note: RetryNote) {
    if (!chat.session.running) return
    val next = if (note.waiting) {
        RetryState(note.attempt, note.limit, retryMessage(note.line), wallClock() + note.waitMs, note.line)
    } else {
        null
    }
    if (next == chat.session.retry) return
    chat.session = chat.session.copy(retry = next)
    if (chat === shown()) throttle.poke()
}

/** 终端那一句「重试 3/8：HTTP 429: …」（英文「Retry 3/8: …」）去掉开头的「重试 3/8：」，剩下出错的原话；对不上这个样子的原样交回。 */
internal fun retryMessage(line: String): String = RETRY_HEAD.find(line)?.let { line.substring(it.range.last + 1) } ?: line

private val RETRY_HEAD = Regex("^[^\\d]*\\d+/\\d+(：|:\\s?)")

/** 核心对一个不在内存里的会话发来了东西：先收下（不丢），记着这一份不全，切过去时照常 session/load。 */
internal fun Engine.adopt(sid: String): Chat {
    val chat = Chat(wallClock)
    val info = _sessions.value.firstOrNull { it.sessionId == sid }
    chat.session = OpenSession(
        status = SessionStatus.Open,
        sessionId = sid,
        title = info?.title,
        cwd = info?.cwd.orEmpty(),
        commands = commandsSeen[sid].orEmpty(),
    )
    chat.reload = true
    chats[sid] = chat
    return chat
}
