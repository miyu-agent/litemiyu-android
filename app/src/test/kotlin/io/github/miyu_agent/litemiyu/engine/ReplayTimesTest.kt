package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.acp.SessionUpdate
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 载入旧会话时每一步带上用时（docs/01 第七节）：思考、工具调用照核心给的时刻记起止，步骤照样写用时（[Step.timed]）；记录里没有时刻的照旧不写。
 * 样例是核心 16b6a07 在模拟器上真实的重放（h44/walk/replay-16b6a07/transcript-b.txt，路径和内容截短了）。
 */
class ReplayTimesTest {
    private var now = 5_000_000_000_000L
    private val t = Transcript { now }

    private fun play(json: String) {
        Updates.apply(SessionUpdate.parse(JSONObject(json)), t) { now }
    }

    @Test
    fun replayedStepsKeepTheirTimes() {
        play("""{"_meta":{"litemiyu":{"turn":2}},"content":{"text":"想一想🤔","type":"text"},"sessionUpdate":"user_message_chunk"}""")
        play("""{"_meta":{"litemiyu":{"endedAt":1796319989460,"startedAt":1796319988259,"tookMs":1201}},"content":{"text":"第0步思考🤔第1步思考🤔","type":"text"},"sessionUpdate":"agent_thought_chunk"}""")
        play("""{"content":{"text":"想好了💡","type":"text"},"sessionUpdate":"agent_message_chunk"}""")
        play("""{"_meta":{"litemiyu":{"turn":5}},"content":{"text":"写大文件📄","type":"text"},"sessionUpdate":"user_message_chunk"}""")
        play("""{"_meta":{"litemiyu":{"startedAt":1796319992014}},"content":[],"kind":"edit","locations":[{"path":"/data/local/tmp/lma/h44/work/大文件📄.txt"}],"name":"write","rawInput":{"file_path":"/data/local/tmp/lma/h44/work/大文件📄.txt"},"sessionUpdate":"tool_call","status":"pending","title":"Write 大文件📄.txt","toolCallId":"5/call_big"}""")
        play("""{"_meta":{"litemiyu":{"endedAt":1796319995318,"startedAt":1796319992014,"tookMs":3304}},"sessionUpdate":"tool_call_update","status":"completed","toolCallId":"5/call_big"}""")
        play("""{"content":{"text":"做好了✅","type":"text"},"sessionUpdate":"agent_message_chunk"}""")
        val steps = t.snapshot().filterIsInstance<ChatItem.Steps>().flatMap { it.steps }
        val thought = steps.first { it.kind == StepKind.THOUGHT }
        assertTrue(thought.timed)
        assertEquals(1796319988259L, thought.startedAt)
        assertEquals(1796319989460L, thought.endedAt)
        val write = steps.first { it.id == "5/call_big" }
        assertTrue(write.timed)
        assertEquals(3304L, write.endedAt!! - write.startedAt)
    }

    @Test
    fun oldRecordsWithoutTimesStillWriteNoTime() {
        play("""{"content":{"text":"很早以前的会话","type":"text"},"sessionUpdate":"user_message_chunk"}""")
        play("""{"content":{"text":"想一想","type":"text"},"sessionUpdate":"agent_thought_chunk"}""")
        play("""{"kind":"execute","name":"shell","rawInput":{"command":"ls"},"sessionUpdate":"tool_call","status":"pending","title":"Run ls","toolCallId":"3/c1"}""")
        play("""{"sessionUpdate":"tool_call_update","status":"completed","toolCallId":"3/c1"}""")
        play("""{"content":{"text":"好了","type":"text"},"sessionUpdate":"agent_message_chunk"}""")
        val steps = t.snapshot().filterIsInstance<ChatItem.Steps>().flatMap { it.steps }
        assertEquals(2, steps.size)
        assertFalse(steps.any { it.timed })
    }
}
