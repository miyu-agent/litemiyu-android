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

/** 消息排队（docs/02 第七节第 4 条）：排两条依次发、撤回、立即发送、停下和出错以后照终端接着发、换会话跟着会话、核心退出以后停着。 */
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
    fun sendNowStopsTheTurnAndSendsTheWholeQueueWhenItEnds() = harness { h ->
        run {
            val peer = open()
            val first = runningWithQueue(peer, "马上发", "再发")
            engine.sendNow()
            val cancel = peer.expect("session/cancel")
            assertEquals(EngineHarness.SID, cancel.getJSONObject("params").getString("sessionId"))
            // 核心还没回这一轮的结束：不发。
            peer.expectNothing()
            peer.endTurn(first, "cancelled")
            // 照终端（Ctrl+Enter、两下 Esc）：排着的一起进下一轮
            val now = peer.expect("session/prompt")
            assertEquals("马上发\n\n再发", now.text())
            val s = awaitOpen("interrupted turn has a footer") { it.items.any { i -> i is ChatItem.Footer } }
            assertEquals(TurnOutcome.Cancelled, s.items.filterIsInstance<ChatItem.Footer>().first().outcome)
            awaitQueue("empty") { it.isEmpty && it.held == null }
        }
    }

    @Test
    fun stoppingWithOneQueuedSendsIt() = harness { h ->
        run {
            val peer = open()
            val first = runningWithQueue(peer, "排着的一句🙂")
            engine.cancel()
            peer.expect("session/cancel")
            peer.endTurn(first, "cancelled")
            assertEquals("排着的一句🙂", peer.expect("session/prompt").text())
            awaitQueue("sent, nothing held") { it.isEmpty && it.held == null }
        }
    }

    @Test
    fun stoppingWithThreeQueuedSendsThemTogetherAndThatTurnRunsToTheEnd() = harness { h ->
        run {
            val peer = open()
            val first = runningWithQueue(peer, "一📦", "二", "三🎉")
            engine.cancel()
            peer.expect("session/cancel")
            peer.endTurn(first, "cancelled")
            val next = peer.expect("session/prompt")
            assertEquals("一📦\n\n二\n\n三🎉", next.text())
            awaitOpen("next running") { it.running }
            awaitQueue("empty") { it.isEmpty }
            // 排着的那一轮照常跑完：收尾、不再发什么
            peer.endTurn(next)
            val s = awaitOpen("idle") { !it.running && it.items.count { i -> i is ChatItem.Footer } == 2 }
            assertEquals(listOf(TurnOutcome.Cancelled, TurnOutcome.Done), s.items.filterIsInstance<ChatItem.Footer>().map { it.outcome })
            assertEquals(2, s.items.count { it is ChatItem.User })
            peer.expectNothing()
        }
    }

    @Test
    fun afterAFailedTurnTheQueueGoesOutLikeTheTerminal() = harness { h ->
        run {
            val peer = open()
            val first = runningWithQueue(peer, "排着的", "也排着")
            peer.error(first.get("id"), -32603, "HTTP 429: slow down", json("""{"class":"rate_limited"}"""))
            // 终端里没被听到的话一轮接一轮开，出错了也一样：接着发，不停着、不出提示
            assertEquals("排着的\n\n也排着", peer.expect("session/prompt").text())
            awaitQueue("empty, not held") { it.isEmpty && it.held == null }
        }
    }

    @Test
    fun aStopWithNothingQueuedSendsNothing() = harness { h ->
        run {
            val peer = open()
            assertTrue(engine.send("第一句"))
            val first = peer.expect("session/prompt")
            awaitOpen("running") { it.running }
            engine.cancel()
            peer.expect("session/cancel")
            peer.endTurn(first, "cancelled")
            awaitOpen("idle") { !it.running }
            peer.expectNothing()
        }
    }

    @Test
    fun theQueueStaysWithItsSession() = harness { h ->
        run {
            val peer = open()
            val first = runningWithQueue(peer, "留在第一个会话")
            // 切到别的会话（第一个还在跑）：那边没有排着的。
            assertTrue(engine.switchTo(other))
            // 离开的会话说过话：不关它（留在内存里、核心里接着开着）
            peer.expect("session/load").let { peer.result(it.get("id"), JSONObject().put("configOptions", EngineHarness.OPTIONS)) }
            awaitOpen("other") { it.sessionId == other.sessionId && !it.replaying }
            awaitQueue("other session has no queue") { it.isEmpty }
            // 切回来：还在内存里，不再载入；队还在。
            val back = SessionInfo(EngineHarness.SID, EngineHarness.WORK, "第一个", null)
            assertTrue(engine.switchTo(back))
            // 那边一句话都没说过：离开时关掉、删掉。
            peer.expect("session/close").let { peer.result(it.get("id"), JSONObject()) }
            peer.expect("session/delete").let { peer.result(it.get("id"), JSONObject()) }
            awaitOpen("back") { it.sessionId == EngineHarness.SID && !it.replaying }
            val q = awaitQueue("queue is back") { !it.isEmpty }
            assertEquals(listOf("留在第一个会话"), q.items.map { it.text })
            // 这一轮做完：排着的发给它自己的会话
            peer.endTurn(first)
            val next = peer.expect("session/prompt")
            assertEquals(EngineHarness.SID, next.getJSONObject("params").getString("sessionId"))
            assertEquals("留在第一个会话", next.text())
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

    /** 终端 `/stop`（h96）：全部停下以后排着的话留着不发，你下次说话时和那一句一起发出去。 */
    @Test
    fun afterStopEverythingTheQueueWaitsForYourNextMessage() = harness { h ->
        run {
            val peer = open()
            val first = runningWithQueue(peer, "排着的一句🙂", "second")
            engine.stopEverything(EngineHarness.SID)
            val all = peer.expect("_litemiyu/session/stop_all")
            peer.endTurn(first, "cancelled")
            peer.result(all.get("id"), json("""{"turn":true,"commands":0,"agents":0,"loop":false}"""))
            val q = awaitQueue("held") { it.held == Hold.STOPPED }
            assertEquals(listOf("排着的一句🙂", "second"), q.items.map { it.text })
            awaitOpen("idle") { !it.running }
            // 停下以后不自己发
            peer.expectNothing()
            assertTrue(engine.send("下一句"))
            assertEquals("排着的一句🙂\n\nsecond\n\n下一句", peer.expect("session/prompt").text())
            awaitQueue("sent") { it.isEmpty && it.held == null }
        }
    }

    @Test
    fun afterStopEverythingSendNowSendsTheHeldOnesTogether() = harness { h ->
        run {
            val peer = open()
            val first = runningWithQueue(peer, "一", "二🙂")
            engine.stopEverything(EngineHarness.SID)
            val all = peer.expect("_litemiyu/session/stop_all")
            // 核心先回了 stop_all、这一轮晚一点才回 cancelled：照样留着
            peer.result(all.get("id"), json("""{"turn":true,"commands":0,"agents":0}"""))
            peer.endTurn(first, "cancelled")
            awaitQueue("held") { it.held == Hold.STOPPED && it.items.size == 2 }
            peer.expectNothing()
            engine.sendNow()
            assertEquals("一\n\n二🙂", peer.expect("session/prompt").text())
        }
    }

    @Test
    fun stopEverythingWhileIdleWithNothingQueuedHoldsNothing() = harness { h ->
        run {
            val peer = open()
            // 闲着、队里没有话：只交核心，不记停着
            val first = runningWithQueue(peer, "留着")
            peer.endTurn(first)
            val second = peer.expect("session/prompt")
            assertEquals("留着", second.text())
            peer.endTurn(second)
            awaitOpen("idle") { !it.running }
            engine.stopEverything(EngineHarness.SID)
            peer.result(peer.expect("_litemiyu/session/stop_all").get("id"), json("""{"turn":false,"commands":0,"agents":0}"""))
            assertTrue("空的队不记停着", engine.queue.value.held == null)
            peer.expectNothing()
        }
    }

    @Test
    fun aPlainStopStillSendsTheQueueAfterAStopEverythingEarlier() = harness { h ->
        run {
            val peer = open()
            val first = runningWithQueue(peer, "甲")
            engine.stopEverything(EngineHarness.SID)
            val all = peer.expect("_litemiyu/session/stop_all")
            peer.endTurn(first, "cancelled")
            peer.result(all.get("id"), json("""{"turn":true,"commands":0,"agents":0}"""))
            awaitQueue("held") { it.held == Hold.STOPPED }
            assertTrue(engine.send("乙"))
            val next = peer.expect("session/prompt")
            assertEquals("甲\n\n乙", next.text())
            // 这一轮里又排了一句、按停止键（只停这一轮）：照旧接着发，不被上一次的全部停下留着
            assertTrue(engine.send("丙"))
            awaitQueue("queued") { it.items.size == 1 }
            engine.cancel()
            peer.expect("session/cancel")
            peer.endTurn(next, "cancelled")
            assertEquals("丙", peer.expect("session/prompt").text())
        }
    }

    private val commands =
        """{"sessionUpdate":"available_commands_update","availableCommands":[
            {"name":"compact","description":"立即压缩上下文","input":{"hint":"给摘要的要求"}},{"name":"clear","description":"清空上下文"}]}"""

    /** 终端一轮在跑时 `/compact`、`/clear` 拒（`turn_running`，h102）：不排进话的队，交回 false（字留在框里）。 */
    @Test
    fun compactAndClearAreNotQueuedWhileATurnRuns() = harness { h ->
        run {
            val peer = open()
            peer.update(commands)
            awaitOpen("commands") { it.commands.size == 2 }
            val first = runningWithQueue(peer)
            assertTrue(!engine.send("/compact 只留结论 📌"))
            assertTrue(!engine.send("/clear"))
            assertTrue("「/clear 一下这个文件夹」是一句话，照排", engine.send("/clear 一下这个文件夹"))
            awaitQueue("queued") { q -> q.items.map { it.text } == listOf("/clear 一下这个文件夹") }
            peer.endTurn(first)
            assertEquals("/clear 一下这个文件夹", peer.expect("session/prompt").text())
        }
    }

    /** 排着的话停着（全部停下以后）时打的核心命令单独交，排着的照旧停着，之后说话时才和那一句并成一句（h102）。 */
    @Test
    fun aCommandWhileTheQueueIsHeldGoesAloneAndTheQueueStaysHeld() = harness { h ->
        run {
            val peer = open()
            peer.update(commands)
            awaitOpen("commands") { it.commands.size == 2 }
            val first = runningWithQueue(peer, "一", "二🙂")
            engine.stopEverything(EngineHarness.SID)
            val all = peer.expect("_litemiyu/session/stop_all")
            peer.endTurn(first, "cancelled")
            peer.result(all.get("id"), json("""{"turn":true,"commands":0,"agents":0,"loop":false}"""))
            awaitQueue("held") { it.held == Hold.STOPPED && it.items.size == 2 }
            awaitOpen("idle") { !it.running }
            assertTrue(engine.send("/compact"))
            val compact = peer.expect("session/prompt")
            assertEquals("/compact", compact.text())
            assertEquals("排着的没被并进去", listOf("一", "二🙂"), texts())
            peer.endTurn(compact)
            awaitOpen("compacted") { !it.running }
            // 命令那一轮结束了也不自己发
            peer.expectNothing()
            assertEquals(Hold.STOPPED, engine.queue.value.held)
            assertTrue(engine.send("下一句"))
            assertEquals("一\n\n二🙂\n\n下一句", peer.expect("session/prompt").text())
        }
    }
}
