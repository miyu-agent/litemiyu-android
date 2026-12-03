package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.acp.TurnUsage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 「/clear」这一轮画成一行系统说明（[SlashNotice]，docs/02 第十一节第 13 条）：不画你的那句话、回答、收尾行。 */
class TranscriptSlashTest {
    private var now = 1_000L
    private fun t() = Transcript { now }
    private fun usage() = TurnUsage(listOf("19:46", "fake/m1"), null, "fake/m1", null, null, null, null, null, null)

    private fun Transcript.said(text: String, reply: String) {
        userMessage(text, live = true)
        messageChunk(reply)
        now += 500
        finishTurn(TurnOutcome.Done, "fake/m1")
    }

    @Test
    fun clearedBecomesOneNoticeLine() {
        val tr = t()
        tr.said("你好🙂", "好的。")
        tr.said("/clear", "上下文已清空。")
        val items = tr.snapshot()
        val last = items.last() as ChatItem.Notice
        assertTrue(last.cleared)
        assertEquals("上下文已清空。", last.text)
        // 你的那句「/clear」、回答、收尾行都没有
        assertFalse(items.any { it is ChatItem.User && it.text.trim() == "/clear" })
        assertEquals(1, items.count { it is ChatItem.Footer })
        assertEquals(listOf("u1", "t1.0.0", "f1", "c2"), items.map { it.key })
    }

    @Test
    fun englishWordsAndSpacesAroundTheCommand() {
        val tr = t()
        tr.said("  /clear \n", "The context was cleared.")
        assertTrue((tr.snapshot().single() as ChatItem.Notice).cleared)
    }

    @Test
    fun nothingToClearKeepsTheCoreWordsAndIsNotCleared() {
        val tr = t()
        tr.said("/clear", "上下文本来就是空的，没有可清空的内容 😶")
        val n = tr.snapshot().single() as ChatItem.Notice
        assertFalse(n.cleared)
        assertEquals("上下文本来就是空的，没有可清空的内容 😶", n.text)
    }

    @Test
    fun usageAfterTheClearAddsNoFooter() {
        val tr = t()
        tr.said("/clear", "上下文已清空。")
        tr.turnUsage(usage())
        assertEquals(1, tr.snapshot().size)
    }

    @Test
    fun otherTextIsAnOrdinaryTurn() {
        val tr = t()
        tr.said("/clear 一下这个文件夹", "好的。")
        tr.said("/clearx", "好的。")
        val items = tr.snapshot()
        assertEquals(2, items.count { it is ChatItem.User })
        assertFalse(items.any { it is ChatItem.Notice })
    }

    @Test
    fun replayedClearIsTheSameLine() {
        val tr = t()
        tr.userMessage("/clear", live = false)
        tr.messageChunk("上下文已清空。")
        tr.finishTurn(TurnOutcome.Done, null)
        tr.userMessage("接着说🙂", live = false)
        val items = tr.snapshot()
        assertTrue((items[0] as ChatItem.Notice).cleared)
        assertEquals("接着说🙂", (items[1] as ChatItem.User).text)
    }
}
