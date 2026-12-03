package io.github.miyu_agent.litemiyu.platform

import io.github.miyu_agent.litemiyu.engine.ChatItem
import io.github.miyu_agent.litemiyu.engine.OpenSession
import io.github.miyu_agent.litemiyu.engine.Pending
import io.github.miyu_agent.litemiyu.engine.TurnOutcome

/**
 * 应用不在前台时该发哪些通知（docs/02 第三节的 3）：核心要人确认、模型向人提问、一轮结束（成功或者出错）。
 * 应用在前台时不发；用户自己按了停止的那一轮不发。不碰 Android 的接口，JVM 单元测试测它。
 *
 * 每次 Engine 交出新状态时调 [feed]：和上一次比，新出现的确认、提问，和「刚才在跑、现在不跑了」的一轮结束，各算一件事；
 * [foreground] 为真时这些事照样记下（不会等回到后台再补发），只是不交出去。
 */
class Attention {
    enum class Kind { PERMISSION, QUESTION, DONE, FAILED }

    /** 一件要告诉人的事。[text] 是正文（确认的命令、提问的说明、出错的原因、会话的标题）。 */
    data class Event(val kind: Kind, val sessionId: String?, val text: String?)

    private val seen = HashSet<Any>()
    private var wasRunning = false

    fun feed(open: OpenSession, pending: List<Pending>, foreground: Boolean): List<Event> {
        val out = ArrayList<Event>()
        for (p in pending) {
            if (!seen.add(key(p.id))) continue
            out += when (p) {
                is Pending.Permission -> Event(Kind.PERMISSION, open.sessionId, p.command ?: p.title)
                is Pending.Question -> Event(Kind.QUESTION, open.sessionId, p.message.ifEmpty { p.questions.firstOrNull()?.question })
            }
        }
        // 回答过、收回的请求忘掉（编号以后可能再用）。
        seen.retainAll(pending.map { key(it.id) }.toSet())
        if (wasRunning && !open.running) {
            when (val o = (open.items.lastOrNull() as? ChatItem.Footer)?.outcome) {
                TurnOutcome.Done -> out += Event(Kind.DONE, open.sessionId, open.title)
                TurnOutcome.Cancelled, null -> Unit
                is TurnOutcome.Failed -> out += Event(Kind.FAILED, open.sessionId, o.message)
                TurnOutcome.StepLimit, TurnOutcome.CoreExited -> out += Event(Kind.FAILED, open.sessionId, null)
            }
        }
        wasRunning = open.running
        return if (foreground) emptyList() else out
    }

    /** 编号可能一头是 Int、一头是 Long：按数比。 */
    private fun key(id: Any): Any = if (id is Number) id.toLong() else id
}
