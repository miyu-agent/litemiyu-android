package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.acp.AvailableCommand
import io.github.miyu_agent.litemiyu.acp.SessionUpdate
import io.github.miyu_agent.litemiyu.acp.SlashResult
import io.github.miyu_agent.litemiyu.acp.TurnUsage
import io.github.miyu_agent.litemiyu.acp.compactionMetaOf
import io.github.miyu_agent.litemiyu.acp.slashResultOf
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `/compact`、`/clear` 和自动压缩画成一行系统说明（[SlashNotice]，docs/02 第十四节第 1 条）：照核心给的标记认（docs/01 第八节），
 * 不画你的那句命令、回答、收尾行。样例是核心 16b6a07 在模拟器上真实的收发（h44/walk/notice-16b6a07）。
 */
class TranscriptSlashTest {
    private var now = 1_000L
    private fun t() = Transcript { now }
    private fun usage() = TurnUsage(listOf("19:46", "fake/m1"), null, "fake/m1", null, null, null, null, null, null)
    private val commands = listOf(AvailableCommand("compact", "压缩上下文", "对摘要的要求（可以不写）"), AvailableCommand("clear", "清空上下文", null))

    private fun Transcript.said(text: String, reply: String, notice: SlashResult?) {
        userMessage(text, live = true, command = SlashNotice.isCommand(text, commands))
        messageChunk(reply, notice)
        now += 500
        finishTurn(TurnOutcome.Done, "fake/m1")
    }

    private fun update(json: String) = JSONObject(json)

    @Test
    fun noticeMarksAreReadFromTheRealChunks() {
        val compacted = update("""{"_meta":{"litemiyu":{"notice":{"after":1813,"before":6517,"command":"compact","result":"compacted"}}},"content":{"text":"上下文已压缩：6517 → 1813。","type":"text"},"sessionUpdate":"agent_message_chunk"}""")
        assertEquals(SlashResult("compact", "compacted", 6517, 1813), slashResultOf(compacted))
        val plain = update("""{"content":{"text":"收到🙂","type":"text"},"sessionUpdate":"agent_message_chunk"}""")
        assertNull(slashResultOf(plain))
        val auto = update("""{"_meta":{"litemiyu":{"after":1817,"before":6521,"prepared":false,"trigger":"auto"}},"compactionId":"compaction-2048-2","sessionUpdate":"compaction_update","status":"completed"}""")
        val m = compactionMetaOf(auto)
        assertFalse(m.manual)
        assertEquals(6521L, m.before)
        assertEquals(1817L, m.after)
        assertTrue(compactionMetaOf(update("""{"_meta":{"litemiyu":{"trigger":"manual"}},"compactionId":"c","sessionUpdate":"compaction_update","status":"in_progress"}""")).manual)
    }

    @Test
    fun clearedBecomesOneNoticeLine() {
        val tr = t()
        tr.said("你好🙂", "好的。", null)
        tr.said("/clear", "上下文已清空。", SlashResult("clear", "cleared"))
        val items = tr.snapshot()
        val last = items.last() as ChatItem.Notice
        assertTrue(last.cleared)
        // 你的那句「/clear」、回答、收尾行都没有
        assertFalse(items.any { it is ChatItem.User && it.text.trim() == "/clear" })
        assertEquals(1, items.count { it is ChatItem.Footer })
        assertEquals(listOf("u1", "t1.0.0", "f1"), items.dropLast(1).map { it.key })
    }

    @Test
    fun compactedCarriesTheTwoNumbersAndNoFooter() {
        val tr = t()
        tr.said("  /compact 保留代码片段🍎 \n", "上下文已压缩：6517 → 1813。", SlashResult("compact", "compacted", 6517, 1813))
        val n = tr.snapshot().single() as ChatItem.Notice
        assertEquals(NoticeKind.COMPACTED, n.kind)
        assertEquals(6517L, n.before)
        assertEquals(1813L, n.after)
        tr.turnUsage(usage())
        assertEquals(1, tr.snapshot().size)
    }

    @Test
    fun nothingToDoAndFailedKeepTheCoreWords() {
        val tr = t()
        tr.said("/compact", "没有执行：没有可压缩的内容", SlashResult("compact", "nothing_to_compact"))
        tr.said("/clear", "没有执行：上下文为空 😶", SlashResult("clear", "nothing_to_clear"))
        tr.said("/compact", "压缩失败：HTTP 500", SlashResult("compact", "failed"))
        val n = tr.snapshot().map { it as ChatItem.Notice }
        assertEquals(listOf(NoticeKind.INFO, NoticeKind.INFO, NoticeKind.FAILED), n.map { it.kind })
        assertEquals("没有执行：上下文为空 😶", n[1].text)
        assertFalse(n.any { it.cleared })
    }

    @Test
    fun theCommandIsKnownFromTheCoreListNotFromTheWords() {
        assertTrue(SlashNotice.isCommand("/compact 只留结论", commands))
        assertFalse(SlashNotice.isCommand("/clear", emptyList()))
        assertFalse(SlashNotice.isCommand("/clearx", commands))
        assertFalse(SlashNotice.isCommand("请 /clear 一下", commands))
        // 不是命令的照常一轮：你的话、回答、收尾行
        val tr = t()
        tr.said("/clear 一下这个文件夹🙂", "好的。", null)
        val items = tr.snapshot()
        assertEquals(1, items.count { it is ChatItem.User })
        assertFalse(items.any { it is ChatItem.Notice })
    }

    @Test
    fun aMarkedResultAfterAnUnrecognisedCommandStillDropsTheCommandLine() {
        val tr = t()
        tr.userMessage("/clear", live = true)
        tr.messageChunk("上下文已清空。", SlashResult("clear", "cleared"))
        tr.finishTurn(TurnOutcome.Done, "fake/m1")
        assertTrue((tr.snapshot().single() as ChatItem.Notice).cleared)
    }

    @Test
    fun aCommandThatErrorsSaysWhyAndACancelledOneSaysNothing() {
        val tr = t()
        tr.userMessage("/compact", live = true, command = true)
        tr.finishTurn(TurnOutcome.Failed("会话正忙", null), "fake/m1")
        tr.userMessage("/compact", live = true, command = true)
        tr.finishTurn(TurnOutcome.Cancelled, "fake/m1")
        val n = tr.snapshot().single() as ChatItem.Notice
        assertEquals(NoticeKind.FAILED, n.kind)
        assertEquals("会话正忙", n.text)
    }

    @Test
    fun autoCompactionSitsInsideTheTurn() {
        val tr = t()
        tr.userMessage("长任务🍊", live = true)
        tr.messageChunk("先看看。")
        tr.compactionNote(NoticeKind.COMPACTED, before = 98_000, after = 12_000)
        tr.messageChunk("接着做。")
        tr.finishTurn(TurnOutcome.Done, "fake/m1")
        val items = tr.snapshot()
        assertEquals(listOf("User", "Answer", "Notice", "Answer", "Footer"), items.map { it::class.simpleName })
        assertEquals(12_000L, (items[2] as ChatItem.Notice).after)
    }

    @Test
    fun theCompactionProgressIsKeptUntilTheResultArrives() {
        val tr = t()
        val manual = SessionUpdate.parse(update("""{"_meta":{"litemiyu":{"trigger":"manual"}},"compactionId":"c","sessionUpdate":"compaction_update","status":"in_progress"}"""))
        val done = SessionUpdate.parse(update("""{"_meta":{"litemiyu":{"after":1813,"before":6517,"prepared":false,"trigger":"manual"}},"compactionId":"c","sessionUpdate":"compaction_update","status":"completed"}"""))
        val result = SessionUpdate.parse(update("""{"_meta":{"litemiyu":{"notice":{"after":1813,"before":6517,"command":"compact","result":"compacted"}}},"content":{"text":"上下文已压缩：6517 → 1813。","type":"text"},"sessionUpdate":"agent_message_chunk"}"""))
        var s = OpenSession()
        tr.userMessage("/compact", live = true, command = true)
        s = Updates.apply(manual, tr) { now }!!(s)
        assertEquals(Compacting(manual = true), s.compacting)
        s = Updates.apply(done, tr) { now }!!(s)
        assertEquals(Compacting(manual = true), s.compacting)
        assertTrue(tr.snapshot().isEmpty())
        s = Updates.apply(result, tr) { now }!!(s)
        assertNull(s.compacting)
        assertEquals(NoticeKind.COMPACTED, (tr.snapshot().single() as ChatItem.Notice).kind)
    }

    @Test
    fun autoCompactionDrawsItsResultInTheSameUpdateAsTheProgressGoes() {
        val tr = t()
        val start = SessionUpdate.parse(update("""{"_meta":{"litemiyu":{"trigger":"auto"}},"compactionId":"a","sessionUpdate":"compaction_update","status":"in_progress"}"""))
        val failed = SessionUpdate.parse(update("""{"_meta":{"litemiyu":{"trigger":"auto"}},"compactionId":"a","sessionUpdate":"compaction_update","status":"failed","error":"HTTP 429: 太多请求"}"""))
        tr.userMessage("长任务", live = true)
        var s = Updates.apply(start, tr) { now }!!(OpenSession())
        assertEquals(Compacting(manual = false), s.compacting)
        s = Updates.apply(failed, tr) { now }!!(s)
        assertNull(s.compacting)
        val n = tr.snapshot().last() as ChatItem.Notice
        assertEquals(NoticeKind.COMPACT_FAILED, n.kind)
        assertEquals("HTTP 429: 太多请求", n.text)
    }
}
