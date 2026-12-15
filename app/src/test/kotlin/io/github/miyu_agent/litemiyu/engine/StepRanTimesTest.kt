package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.acp.SessionUpdate
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 重开以后时间线上每一步的用时同现场（帮手一百五十八）：核心给做完的那一条另带这一步真跑的起止（`_meta.litemiyu` 的 `ranAt`、`ranMs`，
 * docs/01 第七节，现场、重放都带），步骤照它写用时。原来现场照收到报文的时刻算（119 ms），重放照「模型开始写这个调用」的时刻算
 * （720 ms，多算了写参数和同一次回答里前面几条调用跑的时间）。样例照模拟器上一轮真实的（h158 runs/new-times：sleep 0.1 那一条）。
 */
class StepRanTimesTest {
    private var now = 5_000_000_000_000L
    private val t = Transcript { now }

    private fun play(json: String) {
        Updates.apply(SessionUpdate.parse(JSONObject(json)), t) { now }
    }

    private fun step(id: String) = t.snapshot().filterIsInstance<ChatItem.Steps>().flatMap { it.steps }.first { it.id == id }

    @Test
    fun aReplayedStepTakesAsLongAsItRan() {
        play("""{"_meta":{"litemiyu":{"turn":1}},"content":{"text":"TIMES","type":"text"},"sessionUpdate":"user_message_chunk"}""")
        play("""{"_meta":{"litemiyu":{"startedAt":1797361372110}},"kind":"execute","name":"shell","rawInput":{"command":"sleep 0.1; echo A","description":"睡一下A😴"},"sessionUpdate":"tool_call","status":"in_progress","title":"睡一下A😴","toolCallId":"1/call_a"}""")
        play("""{"_meta":{"litemiyu":{"endedAt":1797361372830,"startedAt":1797361372110,"tookMs":720,"ranAt":1797361372711,"ranMs":119}},"sessionUpdate":"tool_call_update","status":"completed","toolCallId":"1/call_a","content":[{"type":"content","content":{"type":"text","text":"A\n"}}]}""")
        val a = step("1/call_a")
        assertTrue(a.timed)
        assertEquals(1797361372711L, a.startedAt)
        assertEquals(119L, a.endedAt!! - a.startedAt)
    }

    @Test
    fun aLiveStepTakesTheCoresTimesWhenItHasThem() {
        t.userMessage("TIMES", live = true)
        play("""{"_meta":{"litemiyu":{"preparing":true}},"kind":"execute","name":"shell","sessionUpdate":"tool_call","status":"pending","title":"准备执行命令","toolCallId":"1/~2.0"}""")
        now += 500
        play("""{"_meta":{"litemiyu":{"preparing":false}},"kind":"execute","name":"shell","rawInput":{"command":"sleep 0.1; echo A","description":"睡一下A😴"},"sessionUpdate":"tool_call_update","status":"in_progress","title":"睡一下A😴","toolCallId":"1/~2.0"}""")
        // 收到做完的那一条比它真做完晚了 40 毫秒（应用忙着画别的）：照核心给的算
        now += 160
        play("""{"_meta":{"litemiyu":{"ranAt":${now - 158},"ranMs":118}},"sessionUpdate":"tool_call_update","status":"completed","toolCallId":"1/~2.0","content":[{"type":"content","content":{"type":"text","text":"A\n"}}]}""")
        val a = step("1/~2.0")
        assertTrue(a.timed)
        assertEquals(118L, a.endedAt!! - a.startedAt)
    }

    @Test
    fun withoutTheCoresTimesItStaysAsBefore() {
        t.userMessage("TIMES", live = true)
        play("""{"kind":"execute","name":"shell","rawInput":{"command":"ls"},"sessionUpdate":"tool_call","status":"in_progress","title":"ls","toolCallId":"1/c1"}""")
        now += 75
        play("""{"sessionUpdate":"tool_call_update","status":"completed","toolCallId":"1/c1"}""")
        assertEquals(75L, step("1/c1").let { it.endedAt!! - it.startedAt })
    }
}
