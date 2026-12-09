package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.acp.SessionUpdate
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 回答还在长时核心收掉前面一段里准备了的一步（[Transcript.discardStep]）。先后照真核心在模拟器上发的（帮手一百三十九，假模型 SCENE-PREPCUT：
 * 一次请求里先报调用、后面又出字、截掉结束，核心在这一次请求说完时发 `discarded`）。原来回答的起点没跟着挪，应用崩（key 重了 / fromIndex > toIndex）。
 */
class TranscriptDiscardTest {
    private val clock = { 1_000L }

    private fun Transcript.feed(json: String) = Updates.apply(SessionUpdate.parse(JSONObject(json)), this, true, {}, clock)
    private fun prepared(id: String) = """{"sessionUpdate":"tool_call","toolCallId":"$id","title":"准备写入","kind":"edit","status":"pending","_meta":{"litemiyu":{"preparing":true}}}"""
    private fun discarded(id: String) = """{"sessionUpdate":"tool_call_update","toolCallId":"$id","status":"failed","_meta":{"litemiyu":{"preparing":false,"discarded":true}}}"""
    private fun said(text: String) = """{"sessionUpdate":"agent_message_chunk","content":{"type":"text","text":"$text"}}"""

    private fun assertSound(t: Transcript): List<ChatItem> {
        val items = t.snapshot()
        assertEquals("key 不重", items.size, items.map { it.key }.toSet().size)
        return items
    }

    @Test
    fun aPreparedStepDiscardedWhileTheAnswerAfterItGrows() {
        val t = Transcript(clock)
        t.userMessage("写个文件✍️", live = true)
        t.feed(prepared("call_1"))
        t.feed(said("后面又说了第 1 段话🙂\\n\\n"))
        assertSound(t)
        t.feed(discarded("call_1"))
        t.feed(said("后面又说了第 2 段话🙂\\n\\n"))
        val items = assertSound(t)
        assertEquals(listOf(ChatItem.User::class, ChatItem.Answer::class, ChatItem.Answer::class), items.map { it::class })
        t.feed(said("第 3 段😀"))
        t.finishTurn(TurnOutcome.Done, "m1")
        val done = assertSound(t)
        assertTrue((done.last() as ChatItem.Footer).answer.contains("第 3 段😀"))
        assertEquals(1, done.count { it is ChatItem.User })
    }

    @Test
    fun aDiscardInAnEarlierSegmentKeepsTheOpenSegmentInPlace() {
        val t = Transcript(clock)
        t.userMessage("两步🙂", live = true)
        t.feed(prepared("call_1"))
        t.feed(said("中间一句。"))
        t.feed("""{"sessionUpdate":"tool_call","toolCallId":"call_2","title":"ls","kind":"execute","status":"in_progress"}""")
        t.feed(discarded("call_1"))
        t.feed("""{"sessionUpdate":"tool_call_update","toolCallId":"call_2","status":"completed","content":[{"type":"content","content":{"type":"text","text":"输出📁"}}]}""")
        val items = assertSound(t)
        assertEquals(listOf(ChatItem.User::class, ChatItem.Answer::class, ChatItem.Steps::class), items.map { it::class })
        val steps = (items.last() as ChatItem.Steps).steps
        assertEquals(listOf("call_2"), steps.map { it.id })
        assertEquals(StepStatus.DONE, steps.single().status)
        // 这一轮结束：这一轮的时间线照常标成结束了（这一轮那一句的位置没错开）
        t.finishTurn(TurnOutcome.Done, "m1")
        assertTrue(t.snapshot().filterIsInstance<ChatItem.Steps>().none { it.turnRunning })
    }

    @Test
    fun aDiscardOfTheOnlyStepInTheOpenSegmentDropsIt() {
        val t = Transcript(clock)
        t.userMessage("一步🙂", live = true)
        t.feed(prepared("call_1"))
        t.feed(discarded("call_1"))
        t.feed(said("没写成，换个说法。"))
        val items = assertSound(t)
        assertEquals(listOf(ChatItem.User::class, ChatItem.Answer::class), items.map { it::class })
    }
}
