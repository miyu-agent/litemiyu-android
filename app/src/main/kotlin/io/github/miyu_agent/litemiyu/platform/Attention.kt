package io.github.miyu_agent.litemiyu.platform

import io.github.miyu_agent.litemiyu.engine.TurnEnd
import io.github.miyu_agent.litemiyu.engine.TurnOutcome

/**
 * 应用不在前台时该发哪些通知（docs/02 第三节的 3、第十节）：一轮结束（成功或者出错），哪个会话的都算。（原来还有模型向人提问；核心
 * 027f0ce 起不再问人，去掉了。）应用在前台时不发系统通知（不在看的会话有事时应用里另有横幅，Engine 的 otherNote）；用户自己按了停止的
 * 那一轮不发。不碰 Android 的接口，JVM 单元测试测它。Engine 交出一条 [TurnEnd] 时调 [ended]；[foreground] 为真时不交出去。
 */
class Attention {
    enum class Kind { DONE, FAILED }

    /** 一件要告诉人的事。[text] 是正文（出错的原因、会话的标题）。点了回到会话 [sessionId]。 */
    data class Event(val kind: Kind, val sessionId: String?, val text: String?)

    fun ended(e: TurnEnd, foreground: Boolean): Event? {
        val event = when (val o = e.outcome) {
            TurnOutcome.Done -> Event(Kind.DONE, e.sessionId, e.title)
            TurnOutcome.Cancelled -> null
            is TurnOutcome.Failed -> Event(Kind.FAILED, e.sessionId, o.message)
            TurnOutcome.StepLimit, TurnOutcome.CoreExited -> Event(Kind.FAILED, e.sessionId, null)
        }
        return if (foreground) null else event
    }
}
