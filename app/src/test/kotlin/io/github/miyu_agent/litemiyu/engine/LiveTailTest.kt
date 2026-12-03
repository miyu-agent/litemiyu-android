package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.markdown.MdBlock
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 流式时只有正在长的那一块变了：Engine 只换 live，不交新的会话状态（整个对话页不跟着重组）。 */
class LiveTailTest {
    private val t = Transcript { 0L }
    private val session = OpenSession(status = SessionStatus.Open, sessionId = "s", running = true)

    private fun published() = session.copy(items = t.snapshot())

    @Test
    fun growingTheLastParagraphOnlyChangesTheTail() {
        t.userMessage("一", live = true)
        t.messageChunk("第一段。\n\n第二段的开头")
        val before = published()
        t.messageChunk("，接着长")
        val items = t.snapshot()
        assertTrue(LiveTail.onlyTailChanged(before, session, items))
        val tail = items.last() as ChatItem.Answer
        assertTrue(tail.live)
        assertTrue((tail.block as MdBlock.Paragraph).inlines.toString().contains("接着长"))
    }

    @Test
    fun aNewBlockStepOrSessionChangeIsAFullPublish() {
        t.userMessage("一", live = true)
        t.messageChunk("第一段")
        val before = published()
        t.messageChunk("。\n\n第二段")
        assertFalse("a new block", LiveTail.onlyTailChanged(before, session, t.snapshot()))
        val before2 = published()
        t.messageChunk("。")
        assertFalse("the session changed", LiveTail.onlyTailChanged(before2, session.copy(title = "标题"), t.snapshot()))
        val before3 = published()
        t.toolCall(Step("1/a", StepKind.COMMAND, "shell", "Run ls", "ls", null, null, StepStatus.RUNNING, "", emptyList(), null, 0, null))
        assertFalse("a step", LiveTail.onlyTailChanged(before3, session, t.snapshot()))
        val before4 = published()
        t.finishTurn(TurnOutcome.Done, null)
        assertFalse("the turn ended", LiveTail.onlyTailChanged(before4, session, t.snapshot()))
    }

    @Test
    fun aGrowingThoughtOrANewStepInTheLiveSegmentOnlyChangesTheTail() {
        t.userMessage("一", live = true)
        t.thoughtChunk("先想一想🤔")
        val before = published()
        t.thoughtChunk("，再想一想")
        val items = t.snapshot()
        assertTrue("thinking", LiveTail.onlyTailChanged(before, session, items))
        val before2 = session.copy(items = items)
        t.toolCall(Step("1/a", StepKind.COMMAND, "shell", "Run ls", "ls", null, null, StepStatus.RUNNING, "", emptyList(), null, 0, null))
        assertTrue("a new step in the same segment", LiveTail.onlyTailChanged(before2, session, t.snapshot()))
        val before3 = published()
        t.messageChunk("开口了")
        assertFalse("the answer started", LiveTail.onlyTailChanged(before3, session, t.snapshot()))
    }
}
