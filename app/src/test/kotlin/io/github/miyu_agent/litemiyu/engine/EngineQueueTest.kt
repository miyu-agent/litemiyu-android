package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.acp.FakePeer
import io.github.miyu_agent.litemiyu.acp.SessionInfo
import io.github.miyu_agent.litemiyu.acp.json
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 消息排队（docs/02 第七节第 4 条）：排两条依次发、撤回、立即发送、出错和停下以后停着、换会话跟着会话、核心退出。 */
class EngineQueueTest {
    private val other = SessionInfo("01a23800-0000-7000-8000-000000000002", EngineHarness.WORK, "另一个会话", "2026-12-02T17:42:27.21Z")

    private fun JSONObject.text(): String =
        getJSONObject("params").getJSONArray("prompt").getJSONObject(0).getString("text")

    private fun EngineHarness.awaitQueue(what: String, ok: (MessageQueue) -> Boolean) =
        await(what, read = { engine.queue.value }, ok = ok)

    private fun EngineHarness.texts() = engine.queue.value.items.map { it.text }

    private fun FakePeer.endTurn(prompt: JSONObject, reason: String = "end_turn") =
        result(prompt.get("id"), json("""{"stopReason":"$reason"}"""))

    /** 发第一句（开始一轮），再排 [more] 几句；交回第一句的 session/prompt。 */
    private fun EngineHarness.runningWithQueue(peer: FakePeer, vararg more: String): JSONObject {
        assertTrue(engine.send("第一句"))
        val first = peer.expect("session/prompt")
        assertEquals("第一句", first.text())
        awaitOpen("running") { it.running }
        for (m in more) assertTrue(engine.send(m))
        awaitQueue("queued") { q -> q.items.map { it.text } == more.toList() }
        return first
    }

    @Test
    fun twoQueuedMessagesGoOutOneAfterAnother() = harness { h ->
        run {
            val peer = open()
            val first = runningWithQueue(peer, "第二句🙂", "third")
            // 这一轮没结束：排着的一条都不发。
            peer.expectNothing()
            peer.endTurn(first)
            val second = peer.expect("session/prompt")
            assertEquals("第二句🙂", second.text())
            awaitQueue("one left") { it.items.size == 1 }
            assertEquals(listOf("third"), texts())
            // 第二句的那一轮还在跑：第三句不发。
            peer.expectNothing()
            peer.endTurn(second)
            val third = peer.expect("session/prompt")
            assertEquals("third", third.text())
            awaitQueue("empty") { it.isEmpty }
            peer.endTurn(third)
            awaitOpen("idle") { !it.running && it.items.count { i -> i is ChatItem.User } == 3 }
            peer.expectNothing()
        }
    }

    @Test
    fun aQueuedMessageCanBeWithdrawnBackToTheInput() = harness { h ->
        run {
            val peer = open()
            val first = runningWithQueue(peer, "撤回我", "留下")
            val id = engine.queue.value.items[0].id
            assertEquals("撤回我", runBlocking { engine.withdraw(id) }?.text)
            assertEquals(listOf("留下"), texts())
            // 撤回过的（或者已经发出去的）再撤一次：没有。
            assertNull(runBlocking { engine.withdraw(id) }?.text)
            peer.endTurn(first)
            assertEquals("留下", peer.expect("session/prompt").text())
            awaitQueue("empty") { it.isEmpty }
        }
    }

    @Test
    fun sendNowStopsTheTurnAndSendsTheQueueWhenItEnds() = harness { h ->
        run {
            val peer = open()
            val first = runningWithQueue(peer, "马上发", "再发")
            engine.sendNow()
            val cancel = peer.expect("session/cancel")
            assertEquals(EngineHarness.SID, cancel.getJSONObject("params").getString("sessionId"))
            // 核心还没回这一轮的结束：不发。
            peer.expectNothing()
            peer.endTurn(first, "cancelled")
            val now = peer.expect("session/prompt")
            assertEquals("马上发", now.text())
            val s = awaitOpen("interrupted turn has a footer") { it.items.any { i -> i is ChatItem.Footer } }
            assertEquals(TurnOutcome.Cancelled, s.items.filterIsInstance<ChatItem.Footer>().first().outcome)
            // 后面的照常：这一轮做完再发。
            assertEquals(listOf("再发"), texts())
            peer.endTurn(now)
            assertEquals("再发", peer.expect("session/prompt").text())
        }
    }

    @Test
    fun afterAFailedTurnTheQueueIsHeldUntilSentAgain() = harness { h ->
        run {
            val peer = open()
            val first = runningWithQueue(peer, "排着的")
            peer.error(first.get("id"), -32603, "HTTP 429: slow down", json("""{"class":"rate_limited"}"""))
            val q = awaitQueue("held") { it.held == Hold.FAILED }
            assertEquals(listOf("排着的"), q.items.map { it.text })
            // 不自动发。
            peer.expectNothing()
            awaitOpen("idle") { !it.running }
            // 人再点发送（「发送」按钮就是立即发送）：从最前面那条接着发，停着的标记去掉。
            engine.sendNow()
            assertEquals("排着的", peer.expect("session/prompt").text())
            awaitQueue("empty, not held") { it.isEmpty && it.held == null }
        }
    }

    @Test
    fun typingAnotherMessageWhileHeldAppendsAndResumesInOrder() = harness { h ->
        run {
            val peer = open()
            val first = runningWithQueue(peer, "先排的")
            engine.cancel()
            peer.expect("session/cancel")
            peer.endTurn(first, "cancelled")
            awaitQueue("held after stop") { it.held == Hold.STOPPED }
            peer.expectNothing()
            assertTrue(engine.send("后打的"))
            // 照排的先后：先发先排的那条，新打的排在后面。
            assertEquals("先排的", peer.expect("session/prompt").text())
            val q = awaitQueue("resumed") { it.held == null && it.items.size == 1 }
            assertEquals("后打的", q.items.single().text)
        }
    }

    @Test
    fun theQueueStaysWithItsSession() = harness { h ->
        run {
            val peer = open()
            val first = runningWithQueue(peer, "留在第一个会话")
            engine.cancel()
            peer.expect("session/cancel")
            peer.endTurn(first, "cancelled")
            awaitQueue("held") { it.held == Hold.STOPPED }
            awaitOpen("idle") { !it.running }
            // 切到别的会话：那边没有排着的。
            assertTrue(engine.switchTo(other))
            peer.expect("session/close").let { peer.result(it.get("id"), JSONObject()) }
            peer.expect("session/load").let { peer.result(it.get("id"), JSONObject().put("configOptions", EngineHarness.OPTIONS)) }
            awaitOpen("other") { it.sessionId == other.sessionId && !it.replaying }
            awaitQueue("other session has no queue") { it.isEmpty }
            // 切回来：还在，照样停着。
            val back = SessionInfo(EngineHarness.SID, EngineHarness.WORK, "第一个", null)
            assertTrue(engine.switchTo(back))
            peer.expect("session/close").let { peer.result(it.get("id"), JSONObject()) }
            // 那边一句话都没说过：离开时删掉。
            peer.expect("session/delete").let { peer.result(it.get("id"), JSONObject()) }
            peer.expect("session/load").let { peer.result(it.get("id"), JSONObject().put("configOptions", EngineHarness.OPTIONS)) }
            awaitOpen("back") { it.sessionId == EngineHarness.SID && !it.replaying }
            val q = awaitQueue("queue is back") { !it.isEmpty }
            assertEquals(listOf("留在第一个会话"), q.items.map { it.text })
            assertEquals(Hold.STOPPED, q.held)
        }
    }

    @Test
    fun whenTheCoreExitsTheQueueIsHeld() = harness { h ->
        run {
            val peer = open()
            runningWithQueue(peer, "核心退出了也留着")
            peer.hangUp()
            val q = awaitQueue("held") { it.held == Hold.CORE_EXITED }
            assertEquals(listOf("核心退出了也留着"), q.items.map { it.text })
            awaitOpen("not running") { !it.running }
        }
    }
}
