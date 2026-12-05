package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.acp.FakePeer
import io.github.miyu_agent.litemiyu.acp.Implementation
import io.github.miyu_agent.litemiyu.acp.json
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Collections
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/** Engine 接假对端（[FakePeer]）：握手、开会话、一轮对话、确认和提问、取消、核心退出和重新启动、节流。 */
class EngineTest {
    private val peers = LinkedBlockingQueue<FakePeer>()
    private val opened = Collections.synchronizedList(mutableListOf<FakePeer>())
    @Volatile
    private var exitHook: ((Int, List<String>) -> Unit)? = null
    private val executor = Executors.newSingleThreadExecutor()
    private val engine = Engine(
        launcher = { onExit ->
            exitHook = onExit
            val p = checkNotNull(peers.poll(5, TimeUnit.SECONDS)) { "no peer queued" }
            opened += p
            p.transport
        },
        workDir = { "/data/work" },
        clientInfo = Implementation("litemiyu-android-test", null, "0"),
        dispatcher = executor.asCoroutineDispatcher(),
    )

    @After
    fun tearDown() {
        engine.close()
        opened.forEach { it.close() }
        executor.shutdownNow()
    }

    private fun await(what: String, seconds: Long = 5, ok: (OpenSession) -> Boolean): OpenSession {
        val end = System.nanoTime() + seconds * 1_000_000_000
        while (System.nanoTime() < end) {
            val s = engine.open.value
            if (ok(s)) return s
            Thread.sleep(10)
        }
        throw AssertionError("timed out waiting for $what; state: ${engine.open.value}")
    }

    private fun awaitCore(ok: (CoreStatus) -> Boolean): CoreStatus {
        val end = System.nanoTime() + 5_000_000_000
        while (System.nanoTime() < end) {
            if (ok(engine.core.value)) return engine.core.value
            Thread.sleep(10)
        }
        throw AssertionError("core state: ${engine.core.value}")
    }

    private fun FakePeer.expect(method: String): JSONObject {
        while (true) {
            val m = next()
            if (m.optString("method") == method) return m
            // 中间可能夹着别的请求（session/list 取标题）：照空的回。
            if (m.optString("method") == "session/list") result(m.get("id"), json("""{"sessions":[]}"""))
            else throw AssertionError("expected $method, got $m")
        }
    }

    private fun FakePeer.update(update: String, sid: String = SID) =
        notification("session/update", JSONObject().put("sessionId", sid).put("update", JSONObject(update)))

    /** 起核心、握手、开会话，交回对端。 */
    private fun open(): FakePeer {
        val peer = FakePeer()
        peers.put(peer)
        engine.start()
        handshake(peer)
        val new = peer.expect("session/new")
        assertEquals("/data/work", new.getJSONObject("params").getString("cwd"))
        peer.result(new.get("id"), JSONObject().put("sessionId", SID).put("configOptions", OPTIONS))
        await("open") { it.status == SessionStatus.Open }
        return peer
    }

    private fun handshake(peer: FakePeer) {
        val init = peer.expect("initialize")
        val caps = init.getJSONObject("params").getJSONObject("clientCapabilities")
        assertTrue(caps.has("elicitation"))
        peer.result(init.get("id"), json("""{"protocolVersion":1,"agentCapabilities":{"loadSession":true},
            "agentInfo":{"name":"litemiyu","version":"2026.12.0"},"authMethods":[]}"""))
    }

    @Test
    fun aWholeTurn() {
        val peer = open()
        assertEquals(CoreStatus.Ready("litemiyu", "2026.12.0"), engine.core.value)
        assertEquals("m1", engine.open.value.modelOption?.name)
        assertTrue(engine.send("看一下这个文件夹🙂"))
        val prompt = peer.expect("session/prompt")
        assertEquals("看一下这个文件夹🙂", prompt.getJSONObject("params").getJSONArray("prompt").getJSONObject(0).getString("text"))
        await("running") { it.running }
        peer.update("""{"sessionUpdate":"agent_thought_chunk","content":{"type":"text","text":"想一下"}}""")
        peer.update("""{"sessionUpdate":"agent_thought_chunk","content":{"type":"text","text":"再想一下"}}""")
        peer.update("""{"sessionUpdate":"tool_call","toolCallId":"2/c1","title":"Run ls","name":"shell","kind":"execute",
            "status":"in_progress","rawInput":{"command":"ls","description":"列出文件"}}""")
        peer.update("""{"sessionUpdate":"tool_call_update","toolCallId":"2/c1","status":"completed",
            "content":[{"type":"content","content":{"type":"text","text":"a.txt\nb.txt\n"}}]}""")
        peer.update("""{"sessionUpdate":"agent_message_chunk","content":{"type":"text","text":"有两个文件：\n\n- a"}}""")
        peer.update("""{"sessionUpdate":"agent_message_chunk","content":{"type":"text","text":"\n- **b**\n"}}""")
        peer.result(prompt.get("id"), json("""{"stopReason":"end_turn"}"""))
        peer.update("""{"sessionUpdate":"usage_update","used":5100,"size":128000,"cost":{"amount":0.002,"currency":"USD"}}""")
        val list = peer.expect("session/list")
        peer.result(list.get("id"), json("""{"sessions":[{"sessionId":"$SID","cwd":"/data/work","title":"看文件夹"}]}"""))
        val s = await("title and usage") { it.title == "看文件夹" && it.usage != null && !it.running }
        val items = s.items
        assertTrue(items[0] is ChatItem.User)
        val steps = (items[1] as ChatItem.Steps).steps
        assertEquals(listOf(StepKind.THOUGHT, StepKind.COMMAND), steps.map { it.kind })
        assertEquals("想一下再想一下", steps[0].text)
        assertEquals("a.txt\nb.txt\n", steps[1].text)
        assertEquals(StepStatus.DONE, steps[1].status)
        val answer = items.filterIsInstance<ChatItem.Answer>()
        assertEquals(2, answer.size)
        assertFalse(answer.any { it.live })
        val footer = items.last() as ChatItem.Footer
        assertEquals(TurnOutcome.Done, footer.outcome)
        assertEquals("fake/m1", footer.model)
        assertEquals(Usage(5100, 128000, s.usage!!.cost), s.usage)
        assertEquals("看文件夹", engine.sessions.value.single().title)
    }

    @Test
    fun availableCommandsAreKeptOnTheSessionEvenWhenTheyArriveBeforeTheAnswer() {
        val peer = FakePeer()
        peers.put(peer)
        engine.start()
        handshake(peer)
        val new = peer.expect("session/new")
        // 先到（会话编号还没交回来）：照样记下，拿到编号以后补上
        peer.update("""{"sessionUpdate":"available_commands_update","availableCommands":[
            {"name":"compact","description":"压缩上下文 🗜️","input":{"hint":"想留下的重点"}},
            {"name":"clear","description":"清空上下文"}]}""")
        peer.result(new.get("id"), JSONObject().put("sessionId", SID).put("configOptions", OPTIONS))
        val s = await("commands") { it.status == SessionStatus.Open && it.commands.isNotEmpty() }
        assertEquals(listOf("compact", "clear"), s.commands.map { it.name })
        assertEquals("想留下的重点", s.commands[0].inputHint)
        // 后来的一条换掉整份
        peer.update("""{"sessionUpdate":"available_commands_update","availableCommands":[{"name":"undo","description":"撤回上一轮"}]}""")
        await("replaced") { it.commands.map { c -> c.name } == listOf("undo") }
    }

    @Test
    fun aFailedTurnCarriesTheCoreMessageAndClass() {
        val peer = open()
        engine.send("SCENE-429")
        val prompt = peer.expect("session/prompt")
        peer.error(prompt.get("id"), -32603, "HTTP 429: slow down", json("""{"class":"rate_limited"}"""))
        val s = await("failed") { !it.running && it.items.lastOrNull() is ChatItem.Footer }
        assertEquals(TurnOutcome.Failed("HTTP 429: slow down", "rate_limited"), (s.items.last() as ChatItem.Footer).outcome)
        // 结束了可以接着说。
        assertTrue(engine.send("再来"))
    }

    @Test
    fun cancelSendsSessionCancelAndEndsAsCancelled() {
        val peer = open()
        engine.send("SCENE-SLOW")
        val prompt = peer.expect("session/prompt")
        await("running") { it.running }
        // 第二轮（B-6）起在跑时说的话排进队里（以前是不接、交回 false）；停下以后照终端接着发（EngineQueueTest 细看）。
        assertTrue("a message while running is queued", engine.send("插话"))
        engine.cancel()
        val cancel = peer.expect("session/cancel")
        assertEquals(SID, cancel.getJSONObject("params").getString("sessionId"))
        peer.result(prompt.get("id"), json("""{"stopReason":"cancelled"}"""))
        val next = peer.expect("session/prompt")
        val s = await("cancelled, queue sent") { it.running && it.items.any { i -> i is ChatItem.Footer } }
        assertEquals(TurnOutcome.Cancelled, s.items.filterIsInstance<ChatItem.Footer>().single().outcome)
        assertEquals("插话", next.getJSONObject("params").getJSONArray("prompt").getJSONObject(0).getString("text"))
        assertTrue(engine.queue.value.isEmpty)
    }

    @Test
    fun questionsAreAnsweredThroughTheEngine() {
        val peer = open()
        peer.request(8, "elicitation/create", json("""{"sessionId":"$SID","mode":"form","message":"请回答",
            "requestedSchema":{"type":"object","properties":{
              "q1":{"type":"string","title":"颜色","description":"选哪个颜色？","enum":["红","绿"]},
              "q1_other":{"type":"string","title":"颜色 (your own answer)"},
              "q2":{"type":"array","title":"功能","items":{"type":"string","enum":["日志","通知"]}},
              "q3":{"type":"string","title":"名字","description":"起个名字"}}}}"""))
        val q = awaitPending() as Pending.Question
        assertEquals(listOf("q1", "q2", "q3"), q.questions.map { it.field })
        assertEquals("q1_other", q.questions[0].other)
        assertEquals(listOf(false, true, false), q.questions.map { it.multiple })
        assertEquals(emptyList<String>(), q.questions[2].options.map { it.label })
        engine.answerQuestion(q.id, mapOf("q1" to "绿", "q2" to listOf("日志", "通知"), "q3" to "小米🙂"))
        val form = peer.next().getJSONObject("result")
        assertEquals("accept", form.getString("action"))
        assertEquals(JSONArray(listOf("日志", "通知")).toString(), form.getJSONObject("content").getJSONArray("q2").toString())
        awaitNoPending()

        // 核心收回了：面板消失。
        peer.request(9, "elicitation/create", json("""{"sessionId":"$SID","mode":"form","message":"还有一个问题🙂",
            "requestedSchema":{"type":"object","properties":{"q1":{"type":"string","title":"名字"}}}}"""))
        awaitPending()
        peer.notification("\$/cancel_request", json("""{"requestId":9}"""))
        awaitNoPending()
    }

    /**
     * 核心 2026-12-05 起不再发 session/request_permission。万一来了（旧核心）：回「不支持的方法」（-32601），不摆抽屉、
     * 这一轮不停在那里，后面的回答照常画、照常收尾。
     */
    @Test
    fun aPermissionRequestIsRefusedAsUnsupportedAndTheTurnGoesOn() {
        val peer = open()
        assertTrue(engine.send("推一下代码🚀"))
        val prompt = peer.expect("session/prompt")
        await("running") { it.running }
        peer.update("""{"sessionUpdate":"tool_call","toolCallId":"agent/1","title":"强制推送","kind":"execute","status":"pending"}""")
        peer.request(7, "session/request_permission", json("""{"sessionId":"$SID",
            "toolCall":{"toolCallId":"agent/1","status":"pending","rawInput":{"command":"git push --force origin main",
            "title":"强制推送","hazard":"agent"}},
            "options":[{"optionId":"allow_once","name":"允许本次","kind":"allow_once"},
                       {"optionId":"reject","name":"不允许","kind":"reject_once"}]}"""))
        // 应用在这一轮里还可能问核心别的（照方法认）：跳过那几条，找回答 7 的那一条
        var answer = peer.next()
        while (answer.has("method")) answer = peer.next()
        assertEquals(7, answer.getInt("id"))
        assertEquals(-32601, answer.getJSONObject("error").getInt("code"))
        assertFalse(answer.has("result"))
        assertTrue(engine.pending.value.isEmpty())
        peer.update("""{"sessionUpdate":"tool_call_update","toolCallId":"agent/1","status":"failed",
            "content":[{"type":"content","content":{"type":"text","text":"Not run: 不支持确认"}}]}""")
        peer.update("""{"sessionUpdate":"agent_message_chunk","content":{"type":"text","text":"没推上去，换个办法✅"}}""")
        peer.result(prompt.get("id"), json("""{"stopReason":"end_turn"}"""))
        val s = await("turn ended") { !it.running && it.items.any { i -> i is ChatItem.Footer } }
        assertEquals(TurnOutcome.Done, s.items.filterIsInstance<ChatItem.Footer>().single().outcome)
        assertTrue(engine.pending.value.isEmpty())
    }

    @Test
    fun noModelMakesTheSessionStatusSaySo() {
        val peer = FakePeer()
        peers.put(peer)
        engine.start()
        handshake(peer)
        val new = peer.expect("session/new")
        peer.error(new.get("id"), -32603, "No model is configured")
        val s = await("no model") { it.status is SessionStatus.NoModel }
        assertEquals(SessionStatus.NoModel("No model is configured"), s.status)
        assertFalse(engine.send("你好"))
    }

    @Test
    fun coreExitDuringATurnThenRestartLoadsTheSession() {
        val peer = open()
        engine.send("你好")
        peer.expect("session/prompt")
        peer.update("""{"sessionUpdate":"tool_call","toolCallId":"1/c","title":"Run sleep","name":"shell","status":"in_progress"}""")
        await("step") { it.items.any { i -> i is ChatItem.Steps && i.steps.isNotEmpty() } }
        exitHook!!(9, listOf("thread panicked", "boom"))
        peer.hangUp()
        val core = awaitCore { it is CoreStatus.Exited }
        assertEquals(CoreStatus.Exited(9, listOf("thread panicked", "boom")), core)
        val s = await("abandoned") { !it.running && it.items.lastOrNull() is ChatItem.Footer }
        assertEquals(TurnOutcome.CoreExited, (s.items.last() as ChatItem.Footer).outcome)
        assertEquals(StepStatus.FAILED, (s.items[1] as ChatItem.Steps).steps.single().status)
        assertFalse(engine.send("还在吗"))

        val second = FakePeer()
        peers.put(second)
        engine.restart()
        handshake(second)
        val load = second.expect("session/load")
        assertEquals(SID, load.getJSONObject("params").getString("sessionId"))
        assertEquals("/data/work", load.getJSONObject("params").getString("cwd"))
        await("replaying") { it.replaying }
        second.update("""{"sessionUpdate":"user_message_chunk","content":{"type":"text","text":"你好"}}""")
        second.update("""{"sessionUpdate":"agent_message_chunk","content":{"type":"text","text":"在。"}}""")
        second.result(load.get("id"), JSONObject().put("configOptions", OPTIONS))
        val list = second.expect("session/list")
        second.result(list.get("id"), json("""{"sessions":[]}"""))
        val after = await("loaded") { it.status == SessionStatus.Open && !it.replaying && it.items.size == 2 }
        assertEquals(CoreStatus.Ready("litemiyu", "2026.12.0"), engine.core.value)
        assertEquals("你好", (after.items[0] as ChatItem.User).text)
        assertTrue(after.items[1] is ChatItem.Answer)
        assertTrue(engine.send("接着说"))
    }

    @Test
    fun streamingIsThrottledAndNothingIsLost() {
        val peer = open()
        val seen = Collections.synchronizedList(mutableListOf<OpenSession>())
        val watcher = CoroutineScope(Dispatchers.Unconfined)
        watcher.launch { engine.open.collect { seen += it } }
        engine.send("SCENE-LONG")
        val prompt = peer.expect("session/prompt")
        val start = System.nanoTime()
        repeat(400) { k ->
            peer.update("""{"sessionUpdate":"agent_message_chunk","content":{"type":"text","text":"第 $k 段。\n\n"}}""")
            if (k % 20 == 0) Thread.sleep(5)
        }
        val ms = (System.nanoTime() - start) / 1_000_000
        peer.result(prompt.get("id"), json("""{"stopReason":"end_turn"}"""))
        val s = await("done") { !it.running }
        watcher.cancel()
        val answers = s.items.filterIsInstance<ChatItem.Answer>()
        assertEquals(400, answers.size)
        // 400 段字：交给界面的次数照 50 毫秒一次算，最多 ms/50 再加头尾几次；远少于 400。
        val streaming = seen.count { it.running }
        assertTrue("published $streaming times in $ms ms", streaming <= ms / 50 + 6)
    }

    private fun awaitPending(): Pending {
        val end = System.nanoTime() + 5_000_000_000
        while (System.nanoTime() < end) {
            engine.pending.value.firstOrNull()?.let { return it }
            Thread.sleep(10)
        }
        throw AssertionError("no pending request")
    }

    private fun awaitNoPending() {
        val end = System.nanoTime() + 5_000_000_000
        while (System.nanoTime() < end) {
            if (engine.pending.value.isEmpty()) return
            Thread.sleep(10)
        }
        throw AssertionError("still pending: ${engine.pending.value}")
    }

    companion object {
        const val SID = "01a237b4-5a15-707d-be9a-75e9fbb1a1f7"
        val OPTIONS: JSONArray = JSONArray(
            """[{"id":"model","name":"Model","category":"model","type":"select","currentValue":"fake/m1",
                "options":[{"value":"fake/m1","name":"m1","description":"fake"},{"value":"fake/m2","name":"m2","description":"fake"}]}]""",
        )
    }
}
