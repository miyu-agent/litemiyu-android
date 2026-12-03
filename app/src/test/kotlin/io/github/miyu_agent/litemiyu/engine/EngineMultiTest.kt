package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.acp.FakePeer
import io.github.miyu_agent.litemiyu.acp.SessionInfo
import io.github.miyu_agent.litemiyu.acp.json
import io.github.miyu_agent.litemiyu.platform.WorkNote
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 几个会话同时运行（docs/02 第十节）：核心来的每条通知照 sessionId 并进那个会话的状态，不丢、不串；切走切回不重载；
 * 会话列表上的标记；收掉闲着的；取消、删除只动一个。
 */
class EngineMultiTest {
    private val a = EngineHarness.SID
    private val b = "01a23800-0000-7000-8000-00000000000b"

    private fun FakePeer.endTurn(prompt: JSONObject, reason: String = "end_turn") =
        result(prompt.get("id"), json("""{"stopReason":"$reason"}"""))

    private fun FakePeer.say(text: String, sid: String) =
        notification("session/update", JSONObject().put("sessionId", sid).put("update", JSONObject()
            .put("sessionUpdate", "agent_message_chunk").put("content", JSONObject().put("type", "text").put("text", text))))

    /** 做完的那一轮的回答原文（收尾行上「复制」的那一份）。 */
    private fun answerText(s: OpenSession): String =
        s.items.filterIsInstance<ChatItem.Footer>().lastOrNull()?.answer.orEmpty()

    /** 页面上看得到 [text]（正在长的那一块在 live 里）。 */
    private fun EngineHarness.showing(text: String): Boolean =
        engine.open.value.items.toString().contains(text) || engine.live.value.toString().contains(text)

    /** 甲（[a]）开着、说了一句在跑；再开乙（[b]）并发一句。交回两个 prompt 请求。 */
    private fun EngineHarness.twoRunning(peer: FakePeer): Pair<JSONObject, JSONObject> {
        assertTrue(engine.send("甲：慢慢写一篇📝"))
        val pa = peer.expect("session/prompt")
        awaitOpen("a running") { it.running }
        engine.newSession()
        val new = peer.expect("session/new")
        peer.result(new.get("id"), JSONObject().put("sessionId", b).put("configOptions", EngineHarness.OPTIONS))
        awaitOpen("b open") { it.sessionId == b && it.status == SessionStatus.Open }
        assertTrue(engine.send("乙：另一件事🚀"))
        val pb = peer.expect("session/prompt")
        assertEquals(b, pb.getJSONObject("params").getString("sessionId"))
        awaitOpen("b running") { it.running && it.sessionId == b }
        return pa to pb
    }

    private fun EngineHarness.switchBack(peer: FakePeer, to: String) {
        assertTrue(engine.switchTo(SessionInfo(to, EngineHarness.WORK, null, null)))
        awaitOpen("back on $to") { it.sessionId == to }
    }

    @Test
    fun twoSessionsStreamAtOnceAndNeverMix() = harness { h ->
        run {
            val peer = open()
            val (pa, pb) = twoRunning(peer)
            // 两边交替来字：中文、表情
            for (k in 0 until 20) {
                peer.say("甲$k🍎", a)
                peer.say("乙$k🍌", b)
            }
            await("b got its text", read = { showing("乙19🍌") }) { it }
            assertTrue(engine.activity.value[a]!!.running && engine.activity.value[b]!!.running)
            // 两个都在跑：「正在工作」的通知写两个
            assertEquals(WorkNote(2, null, null), WorkNote.of(engine.activity.value))
            peer.endTurn(pa)
            peer.endTurn(pb)
            val sb = awaitOpen("b done") { !it.running }
            assertEquals((0 until 20).joinToString("") { "乙$it🍌" }, answerText(sb))
            switchBack(peer, a)
            val sa = awaitOpen("a text") { !it.running }
            assertEquals((0 until 20).joinToString("") { "甲$it🍎" }, answerText(sa))
            assertFalse(answerText(sa).contains("乙"))
        }
    }

    @Test
    fun switchingBackShowsTheSessionAsItIsNowWithoutLoadingIt() = harness { h ->
        run {
            val peer = open()
            val (pa, _) = twoRunning(peer)
            // 看着乙时甲接着出字
            peer.say("甲在后台接着写✍️", a)
            Thread.sleep(150)
            switchBack(peer, a)
            // 没有 session/load、没有 session/close：直接是它现在的样子（还在跑）
            val s = awaitOpen("a as it is") { it.running }
            await("a text", read = { showing("甲在后台接着写✍️") }) { it }
            assertTrue(s.items.first() is ChatItem.User)
            peer.expectNothing()
            peer.endTurn(pa)
            assertEquals("甲在后台接着写✍️", answerText(awaitOpen("a done") { !it.running }))
        }
    }

    @Test
    fun updatesOfASessionNotInViewDoNotTouchThePage() = harness { h ->
        run {
            val peer = open()
            twoRunning(peer)
            peer.say("乙先说一句", b)
            await("b text", read = { showing("乙先说一句") }) { it }
            Thread.sleep(150)
            val openBefore = engine.open.value
            val liveBefore = engine.live.value
            for (k in 0 until 50) peer.say("甲$k", a)
            Thread.sleep(300)
            assertSame(openBefore, engine.open.value)
            assertSame(liveBefore, engine.live.value)
        }
    }

    @Test
    fun aSessionThatFinishesOutOfViewIsMarkedUnseenUntilViewed() = harness { h ->
        run {
            val peer = open()
            val (pa, _) = twoRunning(peer)
            peer.say("甲做完了🎉", a)
            peer.endTurn(pa)
            await("a unseen", read = { engine.activity.value[a] }) { it?.unseen == Unseen.DONE && !it.running }
            assertEquals(OtherNote(a, OtherNote.Kind.DONE, null), engine.otherNote.value)
            // 在看的乙不算没看；乙还在跑：通知照旧写它一个
            assertEquals(b, WorkNote.of(engine.activity.value)?.sessionId)
            switchBack(peer, a)
            await("seen", read = { engine.activity.value[a] }) { it == null }
            assertNull(engine.otherNote.value)
        }
    }

    @Test
    fun aFailedTurnOutOfViewIsMarkedFailed() = harness { h ->
        run {
            val peer = open()
            val (pa, _) = twoRunning(peer)
            peer.error(pa.get("id"), -32603, "HTTP 500：供应商出错了", JSONObject().put("class", "provider"))
            await("a failed", read = { engine.activity.value[a] }) { it?.unseen == Unseen.FAILED }
            assertEquals(OtherNote.Kind.FAILED, engine.otherNote.value?.kind)
        }
    }

    @Test
    fun aQuestionOfAnotherSessionWaitsThereAndIsStillThereWhenSwitchingBack() = harness { h ->
        run {
            val peer = open()
            twoRunning(peer)
            peer.request(41, "elicitation/create", json("""{"sessionId":"$a","mode":"form","message":"甲问：选哪个？🤔",
                "requestedSchema":{"type":"object","properties":{"q1":{"type":"string","title":"颜色","enum":["红","绿"]}}}}"""))
            await("a waiting", read = { engine.activity.value[a] }) { it?.waiting == true }
            // 正在看乙：乙的抽屉上没有甲的提问
            Thread.sleep(100)
            assertTrue(engine.pending.value.isEmpty())
            assertEquals(1, engine.allPending.value.size)
            assertEquals(OtherNote.Kind.WAITING, engine.otherNote.value?.kind)
            switchBack(peer, a)
            val p = await("question back", read = { engine.pending.value }) { it.size == 1 }
            assertEquals("甲问：选哪个？🤔", (p.single() as Pending.Question).message)
            assertEquals(a, p.single().sessionId)
            assertNull(engine.otherNote.value)
        }
    }

    @Test
    fun cancelStopsOnlyTheSessionInView() = harness { h ->
        run {
            val peer = open()
            val (pa, pb) = twoRunning(peer)
            engine.cancel()
            val cancel = peer.expect("session/cancel")
            assertEquals(b, cancel.getJSONObject("params").getString("sessionId"))
            peer.endTurn(pb, "cancelled")
            awaitOpen("b stopped") { !it.running }
            assertTrue(engine.activity.value[a]!!.running)
            // 通知上的「停止」停的是指定的那一个
            engine.cancel(a)
            assertEquals(a, peer.expect("session/cancel").getJSONObject("params").getString("sessionId"))
            peer.endTurn(pa, "cancelled")
            await("all idle", read = { engine.activity.value }) { m -> m.values.none { it.running } }
            assertNull(WorkNote.of(engine.activity.value))
        }
    }

    @Test
    fun deletingARunningSessionStopsItFirst() = harness { h ->
        run {
            val peer = open()
            val (pa, _) = twoRunning(peer)
            engine.deleteSession(a)
            assertEquals(a, peer.expect("session/cancel").getJSONObject("params").getString("sessionId"))
            peer.endTurn(pa, "cancelled")
            peer.expect("session/close").let { peer.result(it.get("id"), JSONObject()) }
            val del = peer.expect("session/delete")
            assertEquals(a, del.getJSONObject("params").getString("sessionId"))
            peer.result(del.get("id"), JSONObject())
            await("a gone", read = { engine.activity.value }) { a !in it }
            // 正在看的乙不动
            assertEquals(b, engine.open.value.sessionId)
            assertTrue(engine.open.value.running)
        }
    }

    @Test
    fun idleSessionsBeyondTheLimitAreClosedButRunningOnesAreKept() = harness { h ->
        run {
            val peer = open()
            assertTrue(engine.send("甲：一直在跑"))
            peer.expect("session/prompt")
            awaitOpen("a running") { it.running }
            // 再开 Engine.KEEP 个，各说一句做完
            val ids = (1..Engine.KEEP).map { "s-$it" }
            for (id in ids) {
                engine.newSession()
                val new = peer.expect("session/new")
                peer.result(new.get("id"), JSONObject().put("sessionId", id).put("configOptions", EngineHarness.OPTIONS))
                awaitOpen("open $id") { it.sessionId == id && it.status == SessionStatus.Open }
                if (id == ids.last()) {
                    // 内存里 1 + KEEP 份，多了一份：最久没用、闲着的 s-1 被关掉；在跑的甲、正在看的不收
                    val close = peer.expect("session/close")
                    assertEquals("s-1", close.getJSONObject("params").getString("sessionId"))
                    peer.result(close.get("id"), JSONObject())
                }
                assertTrue(engine.send("说一句 $id 🙂"))
                peer.endTurn(peer.expect("session/prompt"))
                awaitOpen("done $id") { !it.running && it.sessionId == id }
            }
            // 收掉的再切回去：照编号载入（核心照日志重开）
            switchBack(peer, "s-1")
            peer.expect("session/load").let { peer.result(it.get("id"), JSONObject().put("configOptions", EngineHarness.OPTIONS)) }
            awaitOpen("s-1 loaded") { it.sessionId == "s-1" && it.status == SessionStatus.Open && !it.replaying }
            assertTrue(engine.activity.value[a]!!.running)
        }
    }

    @Test
    fun aSessionTheCoreRestedTakesTheNextPromptAsUsual() = harness { h ->
        run {
            // 核心歇下会话对应用是透明的（实测 RealCoreMultiTest [3]）：照常发 prompt、照常收字
            val peer = open()
            val (pa, pb) = twoRunning(peer)
            peer.endTurn(pa)
            peer.endTurn(pb)
            awaitOpen("b idle") { !it.running }
            switchBack(peer, a)
            assertTrue(engine.send("甲：歇过以后再说一句😴"))
            val p = peer.expect("session/prompt")
            assertEquals(a, p.getJSONObject("params").getString("sessionId"))
            peer.say("醒了☀️", a)
            peer.endTurn(p)
            awaitOpen("a answered") { !it.running && answerText(it).endsWith("醒了☀️") }
        }
    }

    @Test
    fun aSessionNotInMemoryThatTheCoreTalksAboutIsKeptAndLoadedWhenOpened() = harness { h ->
        run {
            val peer = open()
            // 核心自己为一个没打开过的会话开了一轮（后台命令的回报）：收下、不丢，打开时照常载入
            peer.say("后台命令做完了📦", "elsewhere")
            Thread.sleep(100)
            assertEquals(a, engine.open.value.sessionId)
            assertTrue(engine.switchTo(SessionInfo("elsewhere", EngineHarness.WORK, null, null)))
            // 甲一句话都没说过：离开时关掉、删掉
            peer.expect("session/close").let { peer.result(it.get("id"), JSONObject()) }
            peer.expect("session/delete").let { peer.result(it.get("id"), JSONObject()) }
            peer.expect("session/load").let { peer.result(it.get("id"), JSONObject().put("configOptions", EngineHarness.OPTIONS)) }
            awaitOpen("loaded") { it.sessionId == "elsewhere" && !it.replaying }
        }
    }
}
