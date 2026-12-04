package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.acp.SessionInfo
import io.github.miyu_agent.litemiyu.acp.SessionUpdate
import io.github.miyu_agent.litemiyu.acp.WokeNote
import io.github.miyu_agent.litemiyu.acp.json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 会话之间的消息（docs/01 第十七节，docs/02 第二十二节）：叫醒的起因带发来的会话、重放同现场、会话列表上留着几封、发话那一步发给了谁。
 * 形状照帮手六十五在模拟器上对着真核心存下的（`h65/walk/peers-final/transcript-b.txt`）。
 */
class PeersTest {
    private val a = "01a240e2-55db-7a51-8af6-f8f925d33df8"
    private val b = "01a240e2-5bbe-71f6-9624-f428f487e8f3"

    @Test
    fun aMessageFromAnotherSessionOpensATurnWhoseLineGoesToThatSession() {
        val note = WokeNote.parse(json("""{"causes":[{"job":"","kind":"session","line":"从会话 25d33df8「甲会话🅰️」收到消息",
            "session":"$a","title":"甲会话🅰️"}],"sessionId":"$b","state":"started","turn":1}"""))!!
        val t = Transcript { 0L }
        t.wokeTurn(WokeLines.lines(note.causes), WokeLines.jobs(note.causes), sessions = WokeLines.sessions(note.causes))
        val w = t.snapshot().single() as ChatItem.Woke
        assertEquals(listOf("从会话 25d33df8「甲会话🅰️」收到消息"), w.lines)
        // 不是后台任务：点了不开后台面板，切到发来的那个会话
        assertEquals(listOf<String?>(null), w.jobs)
        assertEquals(listOf<String?>(a), w.sessions)
    }

    @Test
    fun theReplayIsDrawnLikeTheLiveOneAndIdleToo() {
        val u = SessionUpdate.parse(json("""{"_meta":{"litemiyu":{"turn":1,"woke":{"causes":[{"job":"","kind":"session","line":"从会话 25d33df8「甲会话🅰️」收到消息",
            "session":"$a","title":"甲会话🅰️"}]}}},"content":{"text":"从会话 25d33df8「甲会话🅰️」收到消息","type":"text"},"sessionUpdate":"user_message_chunk"}"""))
        val t = Transcript { 0L }
        Updates.apply(u, t, true) { 0L }
        val w = t.snapshot().single() as ChatItem.Woke
        assertEquals(listOf<String?>(a), w.sessions)
        val idle = WokeNote.parse(json("""{"causes":[{"job":"","kind":"idle","line":"会话 f487e8f3「乙会话🅱️」回复 · 收到🙂 随便说一句🙂",
            "session":"$b","title":"乙会话🅱️"}],"sessionId":"$a","state":"started","turn":7}"""))!!
        assertEquals(listOf<String?>(b), WokeLines.sessions(idle.causes))
        // 后台任务的照旧只有任务编号
        val cmd = WokeNote.parse(json("""{"causes":[{"job":"j1","kind":"command","line":"后台命令完成 · 睡三秒😴 · 3s","title":"睡三秒😴"}],"sessionId":"$a","state":"started","turn":3}"""))!!
        assertEquals(listOf<String?>("j1"), WokeLines.jobs(cmd.causes))
        assertEquals(listOf<String?>(null), WokeLines.sessions(cmd.causes))
    }

    @Test
    fun theSessionListSaysHowManyMessagesAreWaiting() {
        assertEquals(1, SessionInfo.parse(json("""{"_meta":{"litemiyu":{"mail":1}},"cwd":"/w","sessionId":"$b","title":"乙会话🅱️","updatedAt":"x"}"""))!!.mail)
        assertEquals(0, SessionInfo.parse(json("""{"cwd":"/w","sessionId":"$a","title":"甲会话🅰️","updatedAt":"x"}"""))!!.mail)
    }

    @Test
    fun theSendStepNamesWhereItWent() {
        val call = SessionUpdate.parse(json("""{"_meta":{"litemiyu":{"preparing":false}},"kind":"other","name":"send_message","rawInput":{"to":"f487e8f3",
            "message":"你好🙂"},"sessionUpdate":"tool_call","status":"in_progress","title":"跨会话消息","toolCallId":"20/~1.0"}""")) as SessionUpdate.ToolCall
        val step = Steps.fromCall(call, 0)
        val done = SessionUpdate.parse(json("""{"_meta":{"litemiyu":{"peer":{"job":null,"session":"$b","short":"f487e8f3","title":"乙会话🅱️"}}},
            "content":[{"content":{"text":"Message sent to $b.\n","type":"text"},"type":"content"}],"sessionUpdate":"tool_call_update","status":"completed",
            "toolCallId":"20/~1.0"}""")) as SessionUpdate.ToolCallUpdate
        val after = Steps.apply(step, done, 5)
        assertEquals(StepPeer(b, "f487e8f3", "乙会话🅱️", null, false), after.peer)
        // 那一行写那个会话的名字（不是短编号），不用等宽字
        val subject = StepLines.of(after, "/w").subject as Subject.Text
        assertEquals("乙会话🅱️", subject.text)
        assertEquals(false, subject.mono)
        // 发给父会话的、发给自己派的子代理的
        val parent = SessionUpdate.parse(json("""{"_meta":{"litemiyu":{"peer":{"parent":true}}},"sessionUpdate":"tool_call_update","status":"completed","toolCallId":"20/~1.0"}""")) as SessionUpdate.ToolCallUpdate
        assertEquals(true, Steps.apply(step, parent, 5).peer?.parent)
        // 认不出的（核心不带）：照旧写参数里的编号
        val plain = SessionUpdate.parse(json("""{"sessionUpdate":"tool_call_update","status":"completed","toolCallId":"20/~1.0"}""")) as SessionUpdate.ToolCallUpdate
        assertNull(Steps.apply(step, plain, 5).peer)
    }
}
