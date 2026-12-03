package io.github.miyu_agent.litemiyu.platform

import io.github.miyu_agent.litemiyu.engine.Pending
import io.github.miyu_agent.litemiyu.engine.SessionActivity
import io.github.miyu_agent.litemiyu.engine.TurnEnd
import io.github.miyu_agent.litemiyu.engine.TurnOutcome
import io.github.miyu_agent.litemiyu.platform.Attention.Event
import io.github.miyu_agent.litemiyu.platform.Attention.Kind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 应用不在前台时该不该发通知：确认、提问、一轮结束（成功、出错），哪个会话的都发、点了回到那个会话；在前台时不发；自己停的不发。
 * 还有「正在工作」的通知上写什么（[WorkNote.of]）。
 */
class AttentionTest {
    private val sid = "s1"
    private val other = "s2"
    private val permission = Pending.Permission(7, "运行命令", "rm -r build", null, emptyList(), sessionId = sid)
    private val question = Pending.Question(8L, "选哪个颜色？🎨", emptyList(), sessionId = other)

    @Test
    fun inTheBackgroundEachNewRequestIsOneNotificationOfItsOwnSession() {
        val a = Attention()
        assertTrue(a.pending(emptyList(), foreground = false).isEmpty())
        assertEquals(listOf(Event(Kind.PERMISSION, sid, "rm -r build")), a.pending(listOf(permission), false))
        // 同一个请求再交一次：不再发。
        assertTrue(a.pending(listOf(permission), false).isEmpty())
        // 编号一头是 Int 一头是 Long 也认得出是同一个。
        assertTrue(a.pending(listOf(permission.copy(id = 7L)), false).isEmpty())
        // 别的会话的提问：通知带的是那个会话。
        assertEquals(listOf(Event(Kind.QUESTION, other, "选哪个颜色？🎨")), a.pending(listOf(permission, question), false))
    }

    @Test
    fun theEndOfATurnInAnySessionIsNotifiedButAStopTheUserPressedIsNot() {
        val a = Attention()
        assertEquals(Event(Kind.DONE, sid, "整理下载文件夹"), a.ended(TurnEnd(sid, TurnOutcome.Done, "整理下载文件夹"), false))
        assertEquals(Event(Kind.DONE, other, "乙会话📦"), a.ended(TurnEnd(other, TurnOutcome.Done, "乙会话📦"), false))
        assertEquals(Event(Kind.FAILED, sid, "HTTP 500"), a.ended(TurnEnd(sid, TurnOutcome.Failed("HTTP 500", null), null), false))
        assertEquals(Event(Kind.FAILED, sid, null), a.ended(TurnEnd(sid, TurnOutcome.CoreExited, null), false))
        assertNull(a.ended(TurnEnd(sid, TurnOutcome.Cancelled, "t"), false))
    }

    @Test
    fun nothingIsSentWhileTheAppIsInTheForegroundAndNothingIsMadeUpLater() {
        val a = Attention()
        assertTrue(a.pending(listOf(permission), foreground = true).isEmpty())
        assertNull(a.ended(TurnEnd(sid, TurnOutcome.Done, "t"), foreground = true))
        // 回到后台以后：前台时已经出现过的事不补发。
        assertTrue(a.pending(listOf(permission), foreground = false).isEmpty())
    }

    @Test
    fun anAnsweredRequestIsForgottenSoAReusedIdNotifiesAgain() {
        val a = Attention()
        a.pending(listOf(permission), false)
        a.pending(emptyList(), false)
        assertEquals(1, a.pending(listOf(permission), false).size)
    }

    @Test
    fun theWorkingNoticeNamesOneSessionOrCountsSeveral() {
        assertNull(WorkNote.of(emptyMap()))
        assertNull(WorkNote.of(mapOf(sid to SessionActivity(waiting = true))))
        assertEquals(WorkNote(1, "甲🙂", sid), WorkNote.of(mapOf(sid to SessionActivity(running = true, title = "甲🙂"), other to SessionActivity(waiting = true))))
        assertEquals(WorkNote(2, null, null), WorkNote.of(mapOf(sid to SessionActivity(running = true, title = "甲"), other to SessionActivity(running = true, title = "乙"))))
    }
}
