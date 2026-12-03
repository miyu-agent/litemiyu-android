package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.acp.FakePeer
import io.github.miyu_agent.litemiyu.acp.json
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 提问、确认经 Engine 走一遍（假对端照核心 7c76e0a 的形状说：先报 ask_user 的 tool_call 带参数，再发 elicitation/create，
 * 编号相同）：抽屉拿到选项的说明，交回去的表单，答完以后正文里的记录（这一段在那一步后面断开），取消的记录，载入旧会话时的记录，
 * 确认记下到达的时刻。
 */
class EngineAskTest {
    private val args = """{"questions":[
        {"question":"用哪种数据库？🗄","header":"数据库","options":[
          {"label":"SQLite (Recommended)","description":"单文件，不用另装服务"},{"label":"PostgreSQL","description":"要另装服务"}]},
        {"question":"给项目起个名字"}]}"""

    private val form = """{"type":"object","properties":{
        "q1":{"type":"string","title":"数据库","description":"用哪种数据库？🗄","enum":["SQLite (Recommended)","PostgreSQL"]},
        "q1_other":{"type":"string","title":"数据库 (your own answer)","description":"用哪种数据库？🗄"},
        "q2":{"type":"string","title":"给项目起个名字","description":"给项目起个名字"}}}"""

    private fun EngineHarness.askCall(peer: FakePeer, id: String) {
        peer.update(JSONObject().put("sessionUpdate", "tool_call").put("toolCallId", id).put("title", "ask_user").put("name", "ask_user")
            .put("kind", "other").put("status", "in_progress").put("rawInput", json(args)).toString())
    }

    private fun EngineHarness.ask(peer: FakePeer, id: String): Pending.Question {
        askCall(peer, id)
        peer.request(41, "elicitation/create", json("""{"sessionId":"${EngineHarness.SID}","toolCallId":"$id","mode":"form",
            "message":"Please answer the following questions","requestedSchema":$form}"""))
        return await("question", read = { engine.pending.value.firstOrNull() }) { it is Pending.Question } as Pending.Question
    }

    private fun EngineHarness.answered(peer: FakePeer, id: String, output: String, status: String = "completed") = peer.update(
        JSONObject().put("sessionUpdate", "tool_call_update").put("toolCallId", id).put("status", status)
            .put("content", org.json.JSONArray().put(JSONObject().put("type", "content").put("content", JSONObject().put("type", "text").put("text", output))))
            .toString(),
    )

    @Test
    fun anAnsweredQuestionLeavesARecordAfterItsStep() = harness {
        val peer = open()
        assertTrue(engine.send("建个项目"))
        val prompt = peer.expect("session/prompt")
        awaitOpen("running") { it.running }
        peer.update("""{"sessionUpdate":"agent_thought_chunk","content":{"type":"text","text":"先问一下"}}""")
        val q = ask(peer, "2/c1")
        assertEquals("2/c1", q.toolCallId)
        assertEquals("单文件，不用另装服务", q.questions[0].options[0].description)
        assertTrue(q.questions[0].options[0].recommended)
        assertEquals("数据库", q.questions[0].header)
        assertEquals(emptyList<AskOption>(), q.questions[1].options)
        engine.answerQuestion(q.id, mapOf("q1" to "SQLite (Recommended)", "q1_other" to "以后可能换", "q2" to "小米🙂"))
        val reply = peer.next().getJSONObject("result")
        assertEquals("accept", reply.getString("action"))
        assertEquals("以后可能换", reply.getJSONObject("content").getString("q1_other"))
        answered(peer, "2/c1", "\"用哪种数据库？🗄\" = SQLite (Recommended), 以后可能换\n\"给项目起个名字\" = 小米🙂\nGo on with these answers in mind.\n")
        peer.update("""{"sessionUpdate":"tool_call","toolCallId":"2/c2","title":"Run ls","name":"shell","kind":"execute","status":"in_progress","rawInput":{"command":"ls"}}""")
        peer.result(prompt.get("id"), json("""{"stopReason":"end_turn"}"""))
        val s = awaitOpen("done") { !it.running && it.items.any { i -> i is ChatItem.Asked } }
        val kinds = s.items.map { it::class.simpleName }
        // 用户的话、思考和提问那一段、记录、后面另起的一段、脚注
        assertEquals(listOf("User", "Steps", "Asked", "Steps", "Footer"), kinds)
        assertEquals(listOf("2/c1"), (s.items[1] as ChatItem.Steps).steps.filter { it.tool == "ask_user" }.map { it.id })
        val record = (s.items[2] as ChatItem.Asked).record as AskRecord.Answered
        assertEquals(
            listOf(AskRow("数据库", "SQLite (Recommended), 以后可能换", null), AskRow("给项目起个名字", "小米🙂", null)),
            record.rows,
        )
    }

    @Test
    fun cancellingStopsTheTurnAndLeavesACancelledLine() = harness {
        val peer = open()
        assertTrue(engine.send("问我"))
        val prompt = peer.expect("session/prompt")
        awaitOpen("running") { it.running }
        ask(peer, "1/c1")
        // 抽屉的「取消」：停止这一轮（开着的提问回 cancel、发 session/cancel）
        engine.cancel()
        assertEquals("cancel", peer.next().getJSONObject("result").getString("action"))
        peer.expect("session/cancel")
        await("drawer closed", read = { engine.pending.value }) { it.isEmpty() }
        // 核心 7c76e0a 实测：回了 cancel 的提问它交成「每道都没答」、那一步照样 completed；记录照「取消了」写
        answered(peer, "1/c1", "\"用哪种数据库？🗄\" = (no answer)\n\"给项目起个名字\" = (no answer)\nGo on with these answers in mind.\n")
        peer.result(prompt.get("id"), json("""{"stopReason":"cancelled"}"""))
        val s = awaitOpen("cancelled") { !it.running && it.items.any { i -> i is ChatItem.Asked } }
        assertEquals(AskRecord.Cancelled, s.items.filterIsInstance<ChatItem.Asked>().single().record)
    }

    @Test
    fun replayedHistoryShowsTheRecordToo() = harness {
        val peer = open()
        // 核心 replay.rs：重放时报那一步的 tool_call（带参数）和 tool_call_update（带结果的字），没有提问
        peer.update("""{"sessionUpdate":"user_message_chunk","content":{"type":"text","text":"建个项目"}}""")
        askCall(peer, "0/c1")
        answered(peer, "0/c1", "\"用哪种数据库？🗄\" = PostgreSQL\n\"给项目起个名字\" = (no answer)\nGo on with these answers in mind.\n")
        peer.update("""{"sessionUpdate":"agent_message_chunk","content":{"type":"text","text":"好的。"}}""")
        val s = awaitOpen("replayed") { it.items.any { i -> i is ChatItem.Asked } && it.items.any { i -> i is ChatItem.Answer } }
        val record = s.items.filterIsInstance<ChatItem.Asked>().single().record as AskRecord.Answered
        assertEquals(listOf(AskRow("数据库", "PostgreSQL", null), AskRow("给项目起个名字", null, null)), record.rows)
        assertTrue(engine.pending.value.isEmpty())
    }

    @Test
    fun aPermissionRemembersWhenItArrived() = harness {
        val peer = open()
        val before = System.currentTimeMillis()
        peer.request(7, "session/request_permission", json("""{"sessionId":"${EngineHarness.SID}",
            "toolCall":{"toolCallId":"agent/1","status":"pending","rawInput":{"command":"git push --force origin main","title":"强制推送","hazard":"agent"}},
            "options":[{"optionId":"allow_once","name":"允许本次","kind":"allow_once"},{"optionId":"reject","name":"不允许","kind":"reject_once"}]}"""))
        val p = await("permission", read = { engine.pending.value.firstOrNull() }) { it is Pending.Permission } as Pending.Permission
        assertTrue(p.arrivedAt >= before)
        engine.answerPermission(p.id, "allow_once")
        assertEquals("allow_once", peer.next().getJSONObject("result").getJSONObject("outcome").getString("optionId"))
    }
}
