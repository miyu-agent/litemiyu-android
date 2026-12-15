package io.github.miyu_agent.litemiyu.platform

import io.github.miyu_agent.litemiyu.engine.SessionActivity
import io.github.miyu_agent.litemiyu.engine.Unseen
import io.github.miyu_agent.litemiyu.engine.TurnEnd
import io.github.miyu_agent.litemiyu.engine.TurnOutcome
import io.github.miyu_agent.litemiyu.platform.Attention.Event
import io.github.miyu_agent.litemiyu.platform.Attention.Kind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 应用不在前台时该不该发通知：一轮结束（成功、出错），哪个会话的都发、点了回到那个会话；在前台时不发；自己停的不发。
 * 还有「正在工作」的通知上写什么（[WorkNote.of]）。
 */
class AttentionTest {
    private val sid = "s1"
    private val other = "s2"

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
        assertNull(a.ended(TurnEnd(sid, TurnOutcome.Done, "t"), foreground = true))
    }

    @Test
    fun theWorkingNoticeNamesOneSessionOrCountsSeveral() {
        assertNull(WorkNote.of(emptyMap()))
        assertNull(WorkNote.of(mapOf(sid to SessionActivity(unseen = Unseen.DONE))))
        assertEquals(WorkNote(1, "甲🙂", sid), WorkNote.of(mapOf(sid to SessionActivity(running = true, title = "甲🙂"), other to SessionActivity(unseen = Unseen.DONE))))
        assertEquals(WorkNote(2, null, null), WorkNote.of(mapOf(sid to SessionActivity(running = true, title = "甲"), other to SessionActivity(running = true, title = "乙"))))
    }
}
