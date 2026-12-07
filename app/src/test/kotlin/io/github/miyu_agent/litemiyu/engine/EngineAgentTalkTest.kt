package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.acp.FakePeer
import io.github.miyu_agent.litemiyu.acp.json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 切进子代理以后往它说话、打断它这一轮（docs/01 第三十节，核心 AD-83/84，能力号 `agents` = 2）。收发照帮手一百二十一在模拟器上对着真核心
 * 走出来的（`h121/contract-changes.md` 第一节）：say 当场回 `{}`；它在跑时排着、下一次请求带上的那一刻推一条原话的 `user_message_chunk`；
 * 闲着时叫起来开一轮；停了的回 `-32600 session_stopped`；interrupt 回 `{interrupted}`。旧的核心（`agents` = 1、列表没有 `talkable`）照只读。
 */
class EngineAgentTalkTest {
    private val sid = EngineHarness.SID
    private val child = "01a24054-6594-73be-9d7b-349fbe42803a"

    private fun agent(working: Boolean = true, state: String = "running", talkable: Boolean? = true) =
        """{"activity":{"doing":"tool","tokens":1220,"tool":{"name":"shell","subject":"sleep 6; find /storage/emulated/0/LiteMiyu/projects/demo -name '*.kt'"},
           "tools":["shell"],"working":$working},"command":null,"endedAt":${if (state == "running") "null" else "1796375615000"},"exitCode":null,
           "fork":false,"job":"j1","kind":"agent","label":"（运行中 5s）","reason":${if (state == "running") "null" else "\"done\""},
           "session":"$child","signal":null,"startedAt":1796375602586,"state":"$state","status":"${if (working) "执行命令 · sleep 6" else "完成"}",
           ${if (talkable == null) "" else "\"talkable\":$talkable,"}"title":"查交通🚌","tookMs":5010}"""

    private fun FakePeer.jobs(item: String) {
        val running = if ("\"state\":\"running\"" in item) 1 else 0
        notification("_litemiyu/session/jobs", json("""{"changed":"j1","jobs":[$item],"omitted":0,"running":{"agents":$running,"commands":0},"sessionId":"$sid"}"""))
    }

    private fun texts(items: List<ChatItem>): String = items.joinToString("|") {
        when (it) {
            is ChatItem.User -> "U:${it.text}"
            is ChatItem.Answer -> "A:${it.block}"
            is ChatItem.Footer -> "F:${it.outcome.javaClass.simpleName}"
            else -> it.javaClass.simpleName
        }
    }

    /** 开会话、列出 j1、切进去（[working]：它这一轮在不在跑）。 */
    private fun EngineHarness.viewJ1(agents: Int = 2, working: Boolean = true, talkable: Boolean? = true): FakePeer {
        extraCaps = mapOf("jobs" to 2, "agents" to agents)
        val peer = open()
        peer.jobs(agent(working = working, state = if (working) "running" else "done", talkable = talkable))
        await("listed", read = { engine.jobs.value }) { it.jobs.isNotEmpty() }
        engine.viewAgent("j1")
        val ask = peer.expect("_litemiyu/session/agents/view")
        peer.update("""{"_meta":{"litemiyu":{"turn":2}},"content":{"text":"子任务：查一下去机场的交通🚌","type":"text"},"sessionUpdate":"user_message_chunk"}""", child)
        peer.result(ask.get("id"), json("""{"fork":false,"job":"j1","running":$working,"session":"$child","tag":"子代理 · 查交通🚌"}"""))
        awaitOpen("viewing") { it.status == SessionStatus.Open && !it.replaying && it.agent?.tag == "子代理 · 查交通🚌" }
        return peer
    }

    @Test
    fun anOldCoreKeepsTheSubagentPageReadOnly() = harness { _ ->
        val peer = viewJ1(agents = 1, talkable = null)
        assertFalse(engine.open.value.agent!!.talkable)
        assertFalse(engine.canTalkToAgents)
        assertFalse(engine.sayToAgent("顺便看看地铁🚇"))
        engine.interruptAgent()
        peer.expectNothing()
    }

    @Test
    fun whatYouSayWhileItRunsIsQueuedUntilItsNextRequestCarriesIt() = harness { _ ->
        val peer = viewJ1()
        assertTrue(engine.open.value.agent!!.talkable)
        assertTrue(engine.sayToAgent("顺便看看地铁🚇"))
        val say = peer.expect("_litemiyu/session/agents/say")
        val p = say.getJSONObject("params")
        assertEquals(sid, p.getString("sessionId"))
        assertEquals("j1", p.getString("job"))
        val blocks = p.getJSONArray("prompt")
        assertEquals(1, blocks.length())
        assertEquals("text", blocks.getJSONObject(0).getString("type"))
        assertEquals("顺便看看地铁🚇", blocks.getJSONObject(0).getString("text"))
        // 排着：列在输入框上面，还没进它的对话
        awaitOpen("queued") { it.agent?.queued?.map { q -> q.text } == listOf("顺便看看地铁🚇") }
        peer.result(say.get("id"), json("{}"))
        assertTrue(engine.sayToAgent("还有公交🚌"))
        peer.result(peer.expect("_litemiyu/session/agents/say").get("id"), json("{}"))
        awaitOpen("two queued") { it.agent?.queued?.size == 2 }
        assertFalse(texts(engine.open.value.items).contains("地铁"))
        // 它下一次请求把两句一起带上：核心一句一条推来，这时才进对话（挨着的两句一个气泡，中间空一行），排着的没了
        peer.update("""{"content":{"text":"顺便看看地铁🚇","type":"text"},"sessionUpdate":"user_message_chunk"}""", child)
        peer.update("""{"content":{"text":"还有公交🚌","type":"text"},"sessionUpdate":"user_message_chunk"}""", child)
        peer.update("""{"content":{"text":"地铁和公交都查了✅","type":"text"},"sessionUpdate":"agent_message_chunk"}""", child)
        val s = awaitOpen("carried") { texts(it.items).contains("地铁和公交都查了✅") }
        assertTrue(s.agent!!.queued.isEmpty())
        assertEquals(1, s.items.count { it is ChatItem.User && it.text == "顺便看看地铁🚇\n\n还有公交🚌" })
    }

    @Test
    fun sayingToAnIdleOneWakesItAndIsDrawnOnce() = harness { _ ->
        val peer = viewJ1(working = false)
        assertFalse(engine.open.value.running)
        assertTrue(engine.sayToAgent("再查一下高铁🚄"))
        val say = peer.expect("_litemiyu/session/agents/say")
        peer.result(say.get("id"), json("{}"))
        // 闲着时说的：核心回了就画、开一轮（不排着）
        val s = awaitOpen("drawn") { it.running && texts(it.items).endsWith("U:再查一下高铁🚄") }
        assertTrue(s.agent!!.queued.isEmpty())
        // 列表还说它报完了歇着（叫起来以前的那一条）：不收尾
        peer.jobs(agent(working = false, state = "done"))
        Thread.sleep(150)
        assertTrue(engine.open.value.running)
        // 叫起来了；核心带上时推来的那一句不再画
        peer.jobs(agent(working = true))
        peer.update("""{"content":{"text":"再查一下高铁🚄","type":"text"},"sessionUpdate":"user_message_chunk"}""", child)
        peer.update("""{"content":{"text":"高铁每小时一班🚄","type":"text"},"sessionUpdate":"agent_message_chunk"}""", child)
        awaitOpen("answered") { texts(it.items).contains("高铁每小时一班🚄") }
        assertEquals(1, engine.open.value.items.count { it is ChatItem.User && it.text == "再查一下高铁🚄" })
        // 这一轮完了：回到「完成」，收尾是「完成」
        peer.jobs(agent(working = false, state = "done"))
        val done = awaitOpen("done") { !it.running && it.items.lastOrNull() is ChatItem.Footer }
        assertEquals(TurnOutcome.Done, (done.items.last() as ChatItem.Footer).outcome)
    }

    @Test
    fun aStoppedOneRefusesAndTheWordsGoBackToTheInput() = harness { _ ->
        val peer = viewJ1(working = false)
        val backs = Recorder(engine._takenBack)
        val notes = Recorder(engine._jobNotes)
        assertTrue(engine.sayToAgent("还在吗👋"))
        val say = peer.expect("_litemiyu/session/agents/say")
        peer.error(say.get("id"), -32600, "这个子代理已经停了，不能再往里说话", json("""{"field":"job","reason":"session_stopped"}"""))
        val back = backs.next()
        assertEquals(child, back.sessionId)
        assertEquals("还在吗👋", back.text)
        assertEquals(JobNote.Failed("这个子代理已经停了，不能再往里说话"), notes.next())
        // 输入框收起：列表下一条通知以前也不能说话（列表还写着 talkable 真）
        val s = awaitOpen("read only") { it.agent?.talkable == false }
        assertFalse(texts(s.items).contains("还在吗👋"))
        peer.jobs(agent(working = false, state = "done", talkable = true))
        Thread.sleep(150)
        assertFalse(engine.open.value.agent!!.talkable)
        assertFalse(engine.sayToAgent("再试一次"))
    }

    @Test
    fun theListDecidesWhetherItCanBeTalkedTo() = harness { _ ->
        val peer = viewJ1()
        assertTrue(engine.open.value.agent!!.talkable)
        // 被停掉了：列表里 talkable 假，这一页换成只读
        peer.jobs(agent(working = false, state = "stopped", talkable = false))
        val s = awaitOpen("stopped") { it.agent?.talkable == false && !it.running }
        assertEquals(TurnOutcome.Cancelled, (s.items.last() as ChatItem.Footer).outcome)
    }

    @Test
    fun theStopKeyInterruptsOnlyThisTurn() = harness { _ ->
        val peer = viewJ1()
        engine.interruptAgent()
        val stop = peer.expect("_litemiyu/session/agents/interrupt")
        assertEquals(sid, stop.getJSONObject("params").getString("sessionId"))
        assertEquals("j1", stop.getJSONObject("params").getString("job"))
        peer.result(stop.get("id"), json("""{"interrupted":true}"""))
        // 它欠着回报，列表照旧 running，只是这一轮不在跑了：收成「已中断」，还能说话
        peer.jobs(agent(working = false, state = "running"))
        val s = awaitOpen("interrupted") { !it.running && it.items.lastOrNull() is ChatItem.Footer }
        assertEquals(TurnOutcome.Cancelled, (s.items.last() as ChatItem.Footer).outcome)
        assertTrue(s.agent!!.talkable)
        // 不是停掉它：没有 jobs/stop
        peer.expectNothing()
        // 打断以后说一句：照闲着时说，叫起来、这一轮做完收「完成」
        assertTrue(engine.sayToAgent("接着查📌"))
        peer.result(peer.expect("_litemiyu/session/agents/say").get("id"), json("{}"))
        awaitOpen("again") { it.running }
        peer.jobs(agent(working = true))
        peer.jobs(agent(working = false, state = "done"))
        val done = awaitOpen("done") { !it.running && it.items.lastOrNull() is ChatItem.Footer }
        assertEquals(TurnOutcome.Done, (done.items.last() as ChatItem.Footer).outcome)
    }

    @Test
    fun whenItsLastRequestWasAlreadyOutTheWordsStartItsNextTurn() = harness { _ ->
        val peer = viewJ1()
        peer.update("""{"content":{"text":"查查查查🚌","type":"text"},"sessionUpdate":"agent_message_chunk"}""", child)
        awaitOpen("answering") { texts(it.items).contains("查查查查🚌") }
        assertTrue(engine.sayToAgent("顺便看看地铁🚇"))
        peer.result(peer.expect("_litemiyu/session/agents/say").get("id"), json("{}"))
        awaitOpen("queued") { it.agent?.queued?.size == 1 }
        peer.update("""{"content":{"text":"完了✅","type":"text"},"sessionUpdate":"agent_message_chunk"}""", child)
        // 这一轮最后一次请求已经在路上：核心先推这一句（另开的那一轮的请求），列表随后才说上一轮完了
        peer.update("""{"content":{"text":"顺便看看地铁🚇","type":"text"},"sessionUpdate":"user_message_chunk"}""", child)
        awaitOpen("heard") { it.agent?.queued?.isEmpty() == true && texts(it.items).endsWith("U:顺便看看地铁🚇") }
        peer.jobs(agent(working = false, state = "done"))
        // 上一轮收尾（收尾行在你那一句前面），你那一句是下一轮的开头
        val s = awaitOpen("moved") { !it.running && it.items.any { i -> i is ChatItem.Footer } }
        val footer = s.items.indexOfFirst { it is ChatItem.Footer }
        val said = s.items.indexOfFirst { it is ChatItem.User && it.text == "顺便看看地铁🚇" }
        assertTrue(texts(s.items), footer in 0 until said && said == s.items.size - 1)
        assertEquals(TurnOutcome.Done, (s.items[footer] as ChatItem.Footer).outcome)
        peer.jobs(agent(working = true))
        peer.update("""{"content":{"text":"地铁也查了🚇","type":"text"},"sessionUpdate":"agent_message_chunk"}""", child)
        awaitOpen("answering it") { it.running && texts(it.items).contains("地铁也查了🚇") }
        peer.jobs(agent(working = false, state = "done"))
        val done = awaitOpen("done") { !it.running && it.items.lastOrNull() is ChatItem.Footer }
        assertEquals(2, done.items.count { it is ChatItem.Footer })
        assertEquals(1, done.items.count { it is ChatItem.User && it.text == "顺便看看地铁🚇" })
    }
}
