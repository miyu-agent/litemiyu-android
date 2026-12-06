package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.acp.FakePeer
import io.github.miyu_agent.litemiyu.acp.json
import io.github.miyu_agent.litemiyu.engine.EngineHarness.Companion.OPTIONS
import io.github.miyu_agent.litemiyu.engine.EngineHarness.Companion.SID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicReference

/**
 * 载入的回答和重放的通知谁先被 Engine 处理到（帮手一百零八）：回答由读线程直接交给在等的那一处，重放的通知走事件流。Engine 的线程在写出
 * session/load 以后被占着（负载高时就是这样），等它空下来时核心已经重放完、回答也到了：写完那一刻排进去的「接着等回答」先跑，回答已经在了，
 * 不挂起；重放的通知排在它后面还没处理。原地重放（不出声地重起核心、恢复撤回）这时要照旧等重放的都进了新的那一份再换上，导出要等重放完再写。
 *
 * 造这个先后：传输层写 session/load 以前（还在写的线程上，「接着等回答」还没排进去）往 Engine 的线程塞一件卡住的事（[EngineHarness.holdEngine]）；
 * 对端发完重放、回答，再发一个编号对不上的回答当记号，等读线程把记号也读了（日志里有它：前面的都交出去了）才放开。
 */
class EngineReplayOrderTest {
    private fun EngineHarness.handshake(peer: FakePeer) {
        val init = peer.expect("initialize")
        peer.result(init.get("id"), json("""{"protocolVersion":1,"agentCapabilities":{"loadSession":true},
            "agentInfo":{"name":"litemiyu","version":"2026.12.0"},"authMethods":[]}"""))
    }

    private fun EngineHarness.oneTurn(peer: FakePeer, text: String, answer: String) {
        assertTrue(engine.send(text))
        val prompt = peer.expect("session/prompt")
        peer.update("""{"sessionUpdate":"agent_message_chunk","content":{"type":"text","text":${JSONObject.quote(answer)}}}""")
        peer.result(prompt.get("id"), json("""{"stopReason":"end_turn"}"""))
        awaitOpen("turn done") { !it.running && it.items.any { i -> i is ChatItem.Footer } }
    }

    /** 下一次写出 session/load 时卡住 Engine 的线程；交回放开它的那一把。 */
    private fun EngineHarness.holdOnLoad(): AtomicReference<CountDownLatch> {
        val held = AtomicReference<CountDownLatch>()
        onWrite = { line -> if ("\"session/load\"" in line && held.get() == null) held.set(holdEngine()) }
        return held
    }

    /** 对端发完的都被读线程交出去了（[MARK] 这个对不上编号的回答进了日志）。 */
    private fun EngineHarness.readerPassed(peer: FakePeer) {
        peer.result(MARK, JSONObject())
        await("reader passed the mark", read = { synchronized(logs) { logs.any { "id $MARK" in it } } }) { it }
    }

    /** 核心重放的一轮：你说的、回答、收尾的用量（带这一轮的明细，同真核心：导出、收尾行照它）。 */
    private fun FakePeer.replay(sid: String, you: String, answer: String) {
        fun update(u: String) = notification("session/update", JSONObject().put("sessionId", sid).put("update", json(u)))
        update("""{"sessionUpdate":"user_message_chunk","content":{"type":"text","text":${JSONObject.quote(you)}}}""")
        update("""{"sessionUpdate":"agent_message_chunk","content":{"type":"text","text":${JSONObject.quote(answer)}}}""")
        update("""{"_meta":{"litemiyu":{"turn":{"model":"magpie/opencode-go/deepseek-v4.1-flash","input":1200,"output":40,
            "seconds":1.4,"parts":["10:42","magpie/opencode-go/deepseek-v4.1-flash","1.4s","1.2k(C0%)"]}}},"sessionUpdate":"usage_update","used":1240,"size":128000}""")
    }

    @Test
    fun aQuietRelaunchNeverShowsAnEmptyPageWhenTheAnswerIsHandledFirst() = harness(settingsVersion = null) { _ ->
        val peer = open()
        val you = "整理 /storage/emulated/0/LiteMiyu/笔记/2026-12-07 里的文件📒"
        oneTurn(peer, you, "好的，一共三个文件。")
        val opens = Collections.synchronizedList(mutableListOf<OpenSession>())
        val watch = CoroutineScope(Dispatchers.Unconfined)
        watch.launch { engine.open.collect { opens += it } }
        val second = FakePeer()
        queue(second)
        val held = holdOnLoad()
        assertTrue(runBlocking { engine.relaunchQuietly() })
        handshake(second)
        val load = second.expect("session/load")
        assertNotNull("the engine thread is held", held.get())
        second.replay(SID, you, "Okay, three files in total. 好的✅")
        second.result(load.get("id"), JSONObject().put("configOptions", OPTIONS))
        readerPassed(second)
        held.get().countDown()
        val after = awaitOpen("back in place") { it.items.any { i -> i is ChatItem.Answer && "three files" in i.block.toString() } }
        watch.cancel()
        assertEquals(SessionStatus.Open, after.status)
        assertNeverBlank(opens)
    }

    @Test
    fun wordsSentWhileTheReplayRunsWaitUntilItIsSwappedIn() = harness(settingsVersion = null) { _ ->
        val peer = open()
        val you = "看看 /storage/emulated/0/LiteMiyu/项目/很长的目录名/README.md 写了什么🧐"
        oneTurn(peer, you, "写的是安装步骤。")
        val second = FakePeer()
        queue(second)
        assertTrue(runBlocking { engine.relaunchQuietly() })
        handshake(second)
        val load = second.expect("session/load")
        // 重放的这一阵发的话排着：不在 session/load 回答以前发 session/prompt（核心那头这个会话还没载入好）
        assertTrue(engine.send("接着说第二步👉"))
        second.expectNothing()
        second.replay(SID, you, "It is about installing.")
        second.result(load.get("id"), JSONObject().put("configOptions", OPTIONS))
        val prompt = second.expect("session/prompt")
        assertEquals("接着说第二步👉", prompt.getJSONObject("params").getJSONArray("prompt").getJSONObject(0).getString("text"))
        awaitOpen("sent after the swap") { it.running && it.items.any { i -> i is ChatItem.Answer && "installing" in i.block.toString() } }
        second.result(prompt.get("id"), json("""{"stopReason":"end_turn"}"""))
    }

    @Test
    fun exportingAnotherSessionWaitsForItsWholeReplay() = harness(settingsVersion = null) { _ ->
        val peer = open()
        sessionList = JSONArray().put(JSONObject().put("sessionId", OTHER_SID).put("cwd", EngineHarness.OTHER).put("title", "另一个会话🙂"))
        engine.refreshSessions()
        peer.expect("session/list").let { peer.result(it.get("id"), JSONObject().put("sessions", sessionList)) }
        await("listed", read = { engine.sessions.value }) { list -> list.any { it.sessionId == OTHER_SID } }
        val held = holdOnLoad()
        val words = Export.Words(you = "你", reply = "回答", thought = "已思考", failed = "失败", refused = "未执行：")
        val result = AtomicReference<Exported?>()
        val exporter = Thread { result.set(runBlocking { engine.exportMarkdown(OTHER_SID, Export.Options(), words) }) }
        exporter.start()
        val load = peer.expect("session/load")
        assertEquals(OTHER_SID, load.getJSONObject("params").getString("sessionId"))
        peer.replay(OTHER_SID, "把 /storage/emulated/0/Download/旅行计划🧳.md 翻成英文", "Here is the travel plan in English.")
        peer.result(load.get("id"), JSONObject().put("configOptions", OPTIONS))
        readerPassed(peer)
        held.get().countDown()
        exporter.join(10_000)
        val md = checkNotNull(result.get()) { "export failed" }.text
        assertTrue(md, "旅行计划🧳.md" in md)
        assertTrue(md, "travel plan in English" in md)
    }

    private companion object {
        const val MARK = 987654321
        const val OTHER_SID = "01a23800-0000-7000-8000-000000000002"
    }
}
