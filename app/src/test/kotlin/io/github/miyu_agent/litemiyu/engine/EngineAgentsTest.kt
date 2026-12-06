package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.acp.FakePeer
import io.github.miyu_agent.litemiyu.acp.SessionInfo
import io.github.miyu_agent.litemiyu.acp.json
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 切进去看子代理的对话（docs/01 第十五节，docs/02 第二十一节）：子会话的编号的东西只进子代理那一份，主会话、别的子代理各是各的；
 * 切回来主会话原样；不看了告诉核心停推、晚到的丢掉；做完、被停跟着列表收尾。收发照帮手六十在模拟器上对着真核心存下的
 * （`h60/walk/transcript-a.txt`：view 的请求和回答、先发的重放、之后照现场推的、带 status 的列表通知）。
 */
class EngineAgentsTest {
    private val sid = EngineHarness.SID
    private val child = "01a24054-6594-73be-9d7b-349fbe42803a"
    private val child2 = "01a24054-bc9b-7fa3-bfc4-696b1125929f"
    private val other = "01a23e9a-d1a8-7f58-ac98-801d444e96c1"

    private fun agent(job: String, session: String, title: String, status: String, working: Boolean = true, state: String = "running", tokens: Int = 1220) =
        """{"activity":{"doing":"tool","tokens":$tokens,"tool":{"name":"shell","subject":"sleep 3; echo 子任务完成✅"},"tools":["shell"],"working":$working},
           "command":null,"endedAt":${if (state == "running") "null" else "1796375615000"},"exitCode":null,"fork":false,"job":"$job","kind":"agent",
           "label":"（运行中 5s）","reason":${if (state == "running") "null" else "\"done\""},"session":"$session","signal":null,"startedAt":1796375602586,
           "state":"$state","status":"$status","title":"$title","tookMs":5010}"""

    private fun FakePeer.jobs(vararg items: String, s: String = sid) {
        val running = items.count { "\"state\":\"running\"" in it }
        notification("_litemiyu/session/jobs", json("""{"changed":"j1","jobs":[${items.joinToString(",")}],"omitted":0,
            "running":{"agents":$running,"commands":0},"sessionId":"$s"}"""))
    }

    private fun EngineHarness.openWithAgents(): FakePeer {
        extraCaps = mapOf("jobs" to 1, "agents" to 1)
        return open()
    }

    private fun texts(items: List<ChatItem>): String = items.joinToString("|") {
        when (it) {
            is ChatItem.User -> "U:${it.text}"
            is ChatItem.Answer -> "A:${it.block}"
            is ChatItem.Steps -> "S:" + it.steps.joinToString(",") { s -> s.kind.name + ":" + s.text }
            is ChatItem.Footer -> "F"
            else -> it.javaClass.simpleName
        }
    }

    /** 切进去：先发的重放进子代理那一份；回答以后照它画（只读、「子代理 · 名字」、在跑）。 */
    private fun EngineHarness.viewJ1(peer: FakePeer) {
        peer.jobs(agent("j1", child, "长任务🐢", "执行命令 · sleep 3; echo 子任务完成✅"))
        await("listed", read = { engine.jobs.value }) { it.agents == 1 }
        engine.viewAgent("j1")
        val ask = peer.expect("_litemiyu/session/agents/view")
        assertEquals(sid, ask.getJSONObject("params").getString("sessionId"))
        assertEquals("j1", ask.getJSONObject("params").getString("job"))
        // 正在载入：页面已经是子代理那一份（不先闪一下主会话的新内容）
        awaitOpen("opening") { it.agent?.job == "j1" && it.sessionId == child }
        peer.update("""{"_meta":{"litemiyu":{"turn":2}},"content":{"text":"子任务长：查一下丙🆎","type":"text"},"sessionUpdate":"user_message_chunk"}""", child)
        peer.update("""{"content":{"text":"子代理想第0步🤔丙🆎 ","type":"text"},"sessionUpdate":"agent_thought_chunk"}""", child)
        peer.result(ask.get("id"), json("""{"fork":false,"job":"j1","running":true,"session":"$child","tag":"子代理 · 长任务🐢"}"""))
        val s = awaitOpen("viewing") { it.status == SessionStatus.Open && !it.replaying && it.agent?.tag == "子代理 · 长任务🐢" }
        assertTrue(s.running)
        assertEquals(sid, s.agent?.parent)
        assertTrue(texts(s.items).startsWith("U:子任务长：查一下丙🆎|S:THOUGHT:子代理想第0步🤔丙🆎"))
    }

    @Test
    fun aSubagentsConversationGoesOnlyToItsOwnPageAndTheMainStaysAsItWas() = harness { _ ->
        val peer = openWithAgents()
        // 主会话里先有一句、一段回答
        peer.update("""{"content":{"text":"主会话的回答📣","type":"text"},"sessionUpdate":"agent_message_chunk"}""")
        awaitOpen("main answer") { texts(it.items).contains("主会话的回答📣") }
        viewJ1(peer)
        // 之后照现场推：子会话的编号，进子代理那一份
        peer.update("""{"content":{"text":"第0段回答📝丙🆎 ","type":"text"},"sessionUpdate":"agent_message_chunk"}""", child)
        awaitOpen("child grows") { texts(it.items).contains("第0段回答📝丙🆎") }
        // 主会话这时又来了字：只进主会话那一份，正在看的页面不换一份新的（不重画）
        val before = engine.open.value
        peer.update("""{"content":{"text":"主会话又说了一句🙂","type":"text"},"sessionUpdate":"agent_message_chunk"}""")
        await("main got it", read = { texts(engine.view.transcript.snapshot()) }) { it.contains("主会话又说了一句🙂") }
        Thread.sleep(150)
        assertSame(before, engine.open.value)
        assertFalse(texts(engine.view.transcript.snapshot()).contains("丙🆎"))
        // 不在内存里的子代理的子会话编号不当成一个会话收下
        assertFalse(engine.chats.containsKey(child))
        // 回主会话：告诉核心不看了；页面是主会话现在的样子（含刚才在看子代理时来的那一句）
        engine.backToMain()
        val un = peer.expect("_litemiyu/session/agents/unview")
        assertEquals("j1", un.getJSONObject("params").getString("job"))
        peer.result(un.get("id"), json("""{"job":"j1","viewing":false}"""))
        val main = awaitOpen("back") { it.agent == null && it.sessionId == sid }
        assertTrue(texts(main.items).contains("主会话又说了一句🙂"))
        assertFalse(texts(main.items).contains("丙🆎"))
        // 不看了以后晚到的几条丢掉：不进主会话、不收成一个会话
        peer.update("""{"content":{"text":"晚到的📭","type":"text"},"sessionUpdate":"agent_message_chunk"}""", child)
        Thread.sleep(150)
        assertFalse(texts(engine.open.value.items).contains("晚到的📭"))
        assertFalse(engine.chats.containsKey(child))
    }

    @Test
    fun theTurnEndsWithTheListAndAStoppedOneSaysSo() = harness { _ ->
        val peer = openWithAgents()
        viewJ1(peer)
        // 它这一轮完了（列表的 working 变假），收尾的用量随后到：收尾行一行，不写用时（不知道它什么时候开始的）
        peer.jobs(agent("j1", child, "长任务🐢", "", working = false))
        val done = awaitOpen("turn ended") { !it.running && it.items.lastOrNull() is ChatItem.Footer }
        val f = done.items.last() as ChatItem.Footer
        assertNull(f.elapsedMs)
        assertEquals(TurnOutcome.Done, f.outcome)
        // 父会话又给它发话，它又干起活来：照现场开一轮（重放形状的那一句来了照这一刻开，时间线展开、有用时）
        peer.jobs(agent("j1", child, "长任务🐢", "思考中"))
        awaitOpen("running again") { it.running }
        peer.update("""{"_meta":{"litemiyu":{"turn":9}},"content":{"text":"子任务长：再来一次🔁","type":"text"},"sessionUpdate":"user_message_chunk"}""", child)
        peer.update("""{"content":{"text":"再想一下🤔","type":"text"},"sessionUpdate":"agent_thought_chunk"}""", child)
        val again = awaitOpen("live turn") { texts(it.items).contains("再想一下🤔") }
        assertTrue((again.items.last() as ChatItem.Steps).turnRunning)
        // 被人停了：收尾是「已中断」
        peer.jobs(agent("j1", child, "长任务🐢", "已停止", working = false, state = "stopped"))
        val stopped = awaitOpen("stopped") { !it.running && it.items.lastOrNull() is ChatItem.Footer }
        assertEquals(TurnOutcome.Cancelled, (stopped.items.last() as ChatItem.Footer).outcome)
        assertTrue((stopped.items.last() as ChatItem.Footer).elapsedMs != null)
    }

    /** 孙辈（核心 jobs = 2）：列表里带 parent。 */
    private fun grand(job: String, parent: String, session: String, title: String, status: String, working: Boolean = true, state: String = "running") =
        agent(job, session, title, status, working, state).replace("\"kind\":\"agent\"", "\"kind\":\"agent\",\"parent\":\"$parent\"")

    @Test
    fun aGrandchildIsViewedByItsOwnIdAndEndsWhenItsParentIsStopped() = harness { _ ->
        extraCaps = mapOf("jobs" to 2, "agents" to 1)
        val peer = open()
        peer.jobs(agent("j1", child, "队长🧭", "思考中"), grand("j1.1", "j1", child2, "查交通🚌", "执行命令 · sleep 3"))
        await("listed", read = { engine.jobs.value }) { l -> l.jobs.any { it.parent == "j1" } }
        // 切进孙辈：方法照旧给父会话的 sessionId、孙辈的编号；推来的是孙辈自己的子会话编号
        engine.viewAgent("j1.1")
        val ask = peer.expect("_litemiyu/session/agents/view")
        assertEquals(sid, ask.getJSONObject("params").getString("sessionId"))
        assertEquals("j1.1", ask.getJSONObject("params").getString("job"))
        awaitOpen("opening") { it.agent?.job == "j1.1" && it.sessionId == child2 }
        peer.update("""{"_meta":{"litemiyu":{"turn":1}},"content":{"text":"查一下去公司的公交🚌","type":"text"},"sessionUpdate":"user_message_chunk"}""", child2)
        peer.result(ask.get("id"), json("""{"fork":false,"job":"j1.1","running":true,"session":"$child2","tag":"子代理 · 查交通🚌"}"""))
        val s = awaitOpen("viewing") { it.status == SessionStatus.Open && !it.replaying && it.agent?.tag == "子代理 · 查交通🚌" }
        assertTrue(s.running)
        assertTrue(texts(s.items).startsWith("U:查一下去公司的公交🚌"))
        // 停中间一层（j1）：核心把下面几层照它结束的原因写（stopped），孙辈这一轮收成「已中断」
        peer.jobs(
            agent("j1", child, "队长🧭", "已停止", working = false, state = "stopped"),
            grand("j1.1", "j1", child2, "查交通🚌", "已停止", working = false, state = "stopped"),
        )
        val stopped = awaitOpen("stopped") { !it.running && it.items.lastOrNull() is ChatItem.Footer }
        assertEquals(TurnOutcome.Cancelled, (stopped.items.last() as ChatItem.Footer).outcome)
        // 回主会话（终端 TR-1 点「主会话」回的是主会话，不是上一级）
        engine.backToMain()
        val un = peer.expect("_litemiyu/session/agents/unview")
        assertEquals("j1.1", un.getJSONObject("params").getString("job"))
        peer.result(un.get("id"), json("""{"job":"j1.1","viewing":false}"""))
        awaitOpen("back") { it.agent == null && it.sessionId == sid }
    }

    @Test
    fun twoSubagentsAndSwitchingSessionsKeepThingsApart() = harness { _ ->
        val peer = openWithAgents()
        viewJ1(peer)
        // 换成看另一个：先告诉核心不看第一个了，再要第二个；第一个的东西不进第二个的页面
        peer.jobs(agent("j1", child, "长任务🐢", "回答中"), agent("j2", child2, "查甲🅰️", "思考中"))
        await("two", read = { engine.jobs.value }) { it.agents == 2 }
        engine.viewAgent("j2")
        val un = peer.expect("_litemiyu/session/agents/unview")
        assertEquals("j1", un.getJSONObject("params").getString("job"))
        peer.result(un.get("id"), json("""{"job":"j1","viewing":false}"""))
        val ask = peer.expect("_litemiyu/session/agents/view")
        assertEquals("j2", ask.getJSONObject("params").getString("job"))
        peer.update("""{"_meta":{"litemiyu":{"turn":2}},"content":{"text":"子任务长：查一下甲🅰️","type":"text"},"sessionUpdate":"user_message_chunk"}""", child2)
        peer.result(ask.get("id"), json("""{"fork":false,"job":"j2","running":true,"session":"$child2","tag":"子代理 · 查甲🅰️"}"""))
        val two = awaitOpen("j2") { it.agent?.job == "j2" && !it.replaying }
        assertEquals("U:子任务长：查一下甲🅰️", texts(two.items))
        // 切到别的会话：不看了（unview），页面换成那个会话（离开的空会话照旧关掉、删掉；先后不一定）
        assertTrue(engine.switchTo(SessionInfo(other, EngineHarness.WORK, null, null)))
        var unviewed: JSONObject? = null
        var loaded = false
        while (unviewed == null || !loaded) {
            val m = peer.next()
            when (m.optString("method")) {
                "_litemiyu/session/agents/unview" -> { unviewed = m; peer.result(m.get("id"), json("""{"job":"j2","viewing":false}""")) }
                "session/load" -> { loaded = true; peer.result(m.get("id"), JSONObject().put("configOptions", EngineHarness.OPTIONS)) }
                "_litemiyu/session/jobs/list" -> peer.result(m.get("id"), json("""{"jobs":[],"omitted":0,"running":{"agents":0,"commands":0},"sessionId":"$other"}"""))
                else -> peer.result(m.get("id"), JSONObject())
            }
        }
        assertEquals("j2", unviewed.getJSONObject("params").getString("job"))
        awaitOpen("other") { it.sessionId == other && it.agent == null }
    }

    @Test
    fun aFinishedSubagentFromAnEarlierRunIsReadOnlyAndQuiet() = harness { _ ->
        val peer = openWithAgents()
        // 主会话重开以后列出来的（以前的运行里派的、做完了）：没有 activity，照盘上的只读地看，不在跑
        peer.notification("_litemiyu/session/jobs", json("""{"changed":"j1","jobs":[{"command":null,"endedAt":1796375615000,"exitCode":null,
            "fork":true,"job":"j1","kind":"agent","label":"（完成 12s）","reason":"done","session":"$child","signal":null,"startedAt":1796375602586,
            "state":"done","status":"完成","title":"长任务🐢","tookMs":12414}],"omitted":0,"running":{"agents":0,"commands":0},"sessionId":"$sid"}"""))
        await("listed", read = { engine.jobs.value }) { it.jobs.size == 1 }
        engine.viewAgent("j1")
        val ask = peer.expect("_litemiyu/session/agents/view")
        peer.update("""{"_meta":{"litemiyu":{"turn":2}},"content":{"text":"子任务长：查一下丙🆎","type":"text"},"sessionUpdate":"user_message_chunk"}""", child)
        peer.update("""{"content":{"text":"做好了✅","type":"text"},"sessionUpdate":"agent_message_chunk"}""", child)
        peer.update("""{"_meta":{"litemiyu":{"turn":{"model":"magpie/opencode-go/deepseek-v4.1-flash"}}},"sessionUpdate":"usage_update","used":1420,"size":128000}""", child)
        peer.result(ask.get("id"), json("""{"fork":true,"job":"j1","running":false,"session":"$child","tag":"子代理 · 长任务🐢"}"""))
        val s = awaitOpen("viewing") { it.agent?.job == "j1" && it.status == SessionStatus.Open }
        assertFalse(s.running)
        assertTrue(s.agent!!.fork)
        assertTrue(texts(s.items).startsWith("U:子任务长：查一下丙🆎|A:"))
        // 只读的这一份不算主会话的在跑、不进会话列表上的标记
        assertFalse(engine.activity.value[sid]?.running == true)
    }

    @Test
    fun aSubagentWhoseSessionIsGoneSaysWhyAndCanGoBack() = harness { _ ->
        val peer = openWithAgents()
        peer.jobs(agent("j1", child, "长任务🐢", "完成", working = false, state = "done"))
        await("listed", read = { engine.jobs.value }) { it.jobs.size == 1 }
        engine.viewAgent("j1")
        val ask = peer.expect("_litemiyu/session/agents/view")
        peer.error(ask.get("id"), -32002, "no such session", json("""{"reason":"session_gone","session":"$child"}"""))
        val s = awaitOpen("failed") { it.status is SessionStatus.LoadFailed }
        assertTrue((s.status as SessionStatus.LoadFailed).missing)
        assertEquals("j1", s.agent?.job)
        engine.backToMain()
        peer.expect("_litemiyu/session/agents/unview").let { peer.result(it.get("id"), JSONObject()) }
        awaitOpen("back") { it.agent == null && it.sessionId == sid }
    }
}
