package io.github.miyu_agent.litemiyu.platform

import io.github.miyu_agent.litemiyu.engine.Pending
import io.github.miyu_agent.litemiyu.engine.TurnEnd
import io.github.miyu_agent.litemiyu.engine.TurnOutcome

/**
 * 应用不在前台时该发哪些通知（docs/02 第三节的 3、第十节）：核心要人确认、模型向人提问、一轮结束（成功或者出错），哪个会话的都算。
 * 应用在前台时不发系统通知（不在看的会话有事时应用里另有横幅，Engine 的 otherNote）；用户自己按了停止的那一轮不发。
 * 不碰 Android 的接口，JVM 单元测试测它。
 *
 * - 确认、提问：每次所有会话在等的（[Engine.allPending]）变了时调 [pending]：新出现的各算一件事。
 * - 一轮结束：Engine 交出一条 [TurnEnd] 时调 [ended]。
 * [foreground] 为真时这些事照样记下（不会等回到后台再补发），只是不交出去。
 */
class Attention {
    enum class Kind { PERMISSION, QUESTION, DONE, FAILED }

    /** 一件要告诉人的事。[text] 是正文（确认的命令、提问的说明、出错的原因、会话的标题）。点了回到会话 [sessionId]。 */
    data class Event(val kind: Kind, val sessionId: String?, val text: String?)

    private val seen = HashSet<Any>()

    fun pending(pending: List<Pending>, foreground: Boolean): List<Event> {
        val out = ArrayList<Event>()
        for (p in pending) {
            if (!seen.add(key(p.id))) continue
            out += when (p) {
                is Pending.Permission -> Event(Kind.PERMISSION, p.sessionId, p.command ?: p.title)
                is Pending.Question -> Event(Kind.QUESTION, p.sessionId, p.message.ifEmpty { p.questions.firstOrNull()?.question })
            }
        }
        // 回答过、收回的请求忘掉（编号以后可能再用）。
        seen.retainAll(pending.map { key(it.id) }.toSet())
        return if (foreground) emptyList() else out
    }

    fun ended(e: TurnEnd, foreground: Boolean): Event? {
        val event = when (val o = e.outcome) {
            TurnOutcome.Done -> Event(Kind.DONE, e.sessionId, e.title)
            TurnOutcome.Cancelled -> null
            is TurnOutcome.Failed -> Event(Kind.FAILED, e.sessionId, o.message)
            TurnOutcome.StepLimit, TurnOutcome.CoreExited -> Event(Kind.FAILED, e.sessionId, null)
        }
        return if (foreground) null else event
    }

    /** 编号可能一头是 Int、一头是 Long：按数比。 */
    private fun key(id: Any): Any = if (id is Number) id.toLong() else id
}
