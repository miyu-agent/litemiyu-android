package io.github.miyu_agent.litemiyu.platform

import io.github.miyu_agent.litemiyu.engine.ChatItem
import io.github.miyu_agent.litemiyu.engine.OpenSession
import io.github.miyu_agent.litemiyu.engine.Pending
import io.github.miyu_agent.litemiyu.engine.SessionStatus
import io.github.miyu_agent.litemiyu.engine.TurnOutcome
import io.github.miyu_agent.litemiyu.platform.Attention.Event
import io.github.miyu_agent.litemiyu.platform.Attention.Kind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 应用不在前台时该不该发通知：确认、提问、一轮结束（成功、出错）；在前台时不发；自己停的不发。 */
class AttentionTest {
    private val sid = "s1"
    private fun open(running: Boolean, outcome: TurnOutcome? = null) = OpenSession(
        status = SessionStatus.Open,
        sessionId = sid,
        title = "整理下载文件夹",
        running = running,
        items = listOfNotNull(outcome?.let { ChatItem.Footer("f", 0, "m", 1, it) }),
    )

    private val permission = Pending.Permission(7, "运行命令", "rm -r build", null, emptyList())
    private val question = Pending.Question(8L, "选哪个颜色？", emptyList())

    @Test
    fun inTheBackgroundEachNewRequestAndTheEndOfTheTurnIsOneNotification() {
        val a = Attention()
        assertTrue(a.feed(open(true), emptyList(), foreground = false).isEmpty())
        assertEquals(listOf(Event(Kind.PERMISSION, sid, "rm -r build")), a.feed(open(true), listOf(permission), false))
        // 同一个请求再交一次状态（别的内容变了）：不再发。
        assertTrue(a.feed(open(true), listOf(permission), false).isEmpty())
        // 编号一头是 Int 一头是 Long 也认得出是同一个。
        assertTrue(a.feed(open(true), listOf(permission.copy(id = 7L)), false).isEmpty())
        assertEquals(listOf(Event(Kind.QUESTION, sid, "选哪个颜色？")), a.feed(open(true), listOf(question), false))
        assertEquals(listOf(Event(Kind.DONE, sid, "整理下载文件夹")), a.feed(open(false, TurnOutcome.Done), emptyList(), false))
        // 结束以后再来的状态不重复发。
        assertTrue(a.feed(open(false, TurnOutcome.Done), emptyList(), false).isEmpty())
    }

    @Test
    fun errorsAreNotifiedButAStopTheUserPressedIsNot() {
        val a = Attention()
        a.feed(open(true), emptyList(), false)
        assertEquals(listOf(Event(Kind.FAILED, sid, "HTTP 500")), a.feed(open(false, TurnOutcome.Failed("HTTP 500", null)), emptyList(), false))
        a.feed(open(true), emptyList(), false)
        assertEquals(listOf(Event(Kind.FAILED, sid, null)), a.feed(open(false, TurnOutcome.CoreExited), emptyList(), false))
        a.feed(open(true), emptyList(), false)
        assertTrue(a.feed(open(false, TurnOutcome.Cancelled), emptyList(), false).isEmpty())
    }

    @Test
    fun nothingIsSentWhileTheAppIsInTheForegroundAndNothingIsMadeUpLater() {
        val a = Attention()
        a.feed(open(true), emptyList(), true)
        assertTrue(a.feed(open(true), listOf(permission), foreground = true).isEmpty())
        assertTrue(a.feed(open(false, TurnOutcome.Done), emptyList(), foreground = true).isEmpty())
        // 回到后台以后：前台时已经出现过的事不补发。
        assertTrue(a.feed(open(false, TurnOutcome.Done), emptyList(), foreground = false).isEmpty())
    }

    @Test
    fun anAnsweredRequestIsForgottenSoAReusedIdNotifiesAgain() {
        val a = Attention()
        a.feed(open(true), listOf(permission), false)
        a.feed(open(true), emptyList(), false)
        assertEquals(1, a.feed(open(true), listOf(permission), false).size)
    }
}
