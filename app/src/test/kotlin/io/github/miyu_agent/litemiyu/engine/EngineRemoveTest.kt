package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.acp.FakePeer
import io.github.miyu_agent.litemiyu.acp.json
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * 抽屉的批量删除（[deleteSessions]，照 miyu-web `ui/app.js` 的 removeMany）：照先后一个一个删，正在看的放最后；删成的、没删成的
 * 分开记，没删成的带核心的原话；在跑的先停；核心中途没了的剩下的都记成没删成（原因是 null）；会话列表只在最后取一次。
 */
class EngineRemoveTest {
    private val x = "01a23800-0000-7000-8000-0000000000aa"
    private val y = "01a23800-0000-7000-8000-0000000000bb"

    /** 收 [Engine.removed] 交的结果（订上了再交回）。 */
    private class Results(engine: Engine) : AutoCloseable {
        val got = LinkedBlockingQueue<Removal>()
        private val scope = CoroutineScope(Dispatchers.Default)

        init {
            scope.launch { engine.removed.collect { got.put(it) } }
            val end = System.nanoTime() + 5_000_000_000
            while (engine.removalDone.subscriptionCount.value == 0 && System.nanoTime() < end) Thread.sleep(5)
        }

        fun next(): Removal = checkNotNull(got.poll(5, TimeUnit.SECONDS)) { "no removal result" }

        override fun close() = scope.cancel()
    }

    private fun FakePeer.ok(request: JSONObject) = result(request.get("id"), JSONObject())

    private fun EngineHarness.closeAndDelete(peer: FakePeer, id: String): JSONObject {
        val close = peer.expect("session/close")
        assertEquals(id, close.getJSONObject("params").getString("sessionId"))
        peer.ok(close)
        val del = peer.expect("session/delete")
        assertEquals(id, del.getJSONObject("params").getString("sessionId"))
        return del
    }

    /** 下一条是 session/list（整批删完取一次），回 [left]；之后再没有别的请求。 */
    private fun EngineHarness.listOnceThenQuiet(peer: FakePeer, left: JSONArray = JSONArray()) {
        val list = peer.next()
        assertEquals("session/list", list.getString("method"))
        peer.result(list.get("id"), JSONObject().put("sessions", left))
        assertNull("only one session/list for the whole batch", peer.poll(300))
    }

    /** 一边回 session/list 一边等这一批的结果。 */
    private fun answerListsUntil(peer: FakePeer, results: Results): Removal {
        val end = System.nanoTime() + 5_000_000_000
        while (System.nanoTime() < end) {
            results.got.poll()?.let { return it }
            val line = peer.poll(50) ?: continue
            val m = JSONObject(line)
            assertEquals("session/list", m.optString("method"))
            peer.result(m.get("id"), JSONObject().put("sessions", JSONArray()))
        }
        throw AssertionError("no removal result")
    }

    @Test
    fun allDeletedOneByOneAndTheListIsFetchedOnce() = harness { h ->
        run {
            val peer = open()
            Results(engine).use { results ->
                engine.deleteSessions(listOf(x, y))
                // 一调就先不画（不等核心）
                await("hidden", read = { engine.removal.value }) { it?.hidden == setOf(x, y) }
                peer.ok(closeAndDelete(peer, x))
                await("x done", read = { engine.removal.value }) { it?.done == setOf(x) && it.handled == 1 }
                peer.ok(closeAndDelete(peer, y))
                listOnceThenQuiet(peer)
                val r = results.next()
                assertEquals(listOf(x, y), r.ids)
                assertEquals(setOf(x, y), r.done)
                assertTrue(r.failed.isEmpty())
                assertNull(engine.removal.value)
                // 正在看的没动
                assertEquals(EngineHarness.SID, engine.open.value.sessionId)
            }
        }
    }

    @Test
    fun oneThatTheCoreRefusesComesBackWithTheCoresWords() = harness { h ->
        run {
            val peer = open()
            Results(engine).use { results ->
                engine.deleteSessions(listOf(x, y))
                peer.ok(closeAndDelete(peer, x))
                val del = closeAndDelete(peer, y)
                peer.error(del.get("id"), -32603, "会话在别处开着 🔒")
                // 没删成的当场不再藏着（回到列表上）
                await("y back", read = { engine.removal.value }) { it != null && y !in it.hidden && y in it.failed }
                listOnceThenQuiet(peer, JSONArray().put(JSONObject().put("sessionId", y).put("cwd", EngineHarness.WORK).put("title", "还在🙂")))
                val r = results.next()
                assertEquals(setOf(x), r.done)
                assertEquals(mapOf(y to "会话在别处开着 🔒"), r.failed)
                assertEquals(listOf(y), engine.sessions.value.map { it.sessionId })
            }
        }
    }

    @Test
    fun theCurrentSessionGoesLastThenANewOneOpens() = harness { h ->
        run {
            val peer = open()
            Results(engine).use { results ->
                engine.deleteSessions(listOf(EngineHarness.SID, x))
                // 正在看的排在最后：先删 x，删到它以前对话页还是它
                peer.ok(closeAndDelete(peer, x))
                assertEquals(EngineHarness.SID, engine.open.value.sessionId)
                peer.ok(closeAndDelete(peer, EngineHarness.SID))
                val new = peer.expect("session/new")
                peer.result(new.get("id"), JSONObject().put("sessionId", "fresh-新").put("configOptions", EngineHarness.OPTIONS))
                listOnceThenQuiet(peer)
                assertEquals(setOf(x, EngineHarness.SID), results.next().done)
                awaitOpen("fresh") { it.sessionId == "fresh-新" && it.status == SessionStatus.Open }
            }
        }
    }

    @Test
    fun aRunningOneIsStoppedBeforeItIsDeleted() = harness { h ->
        run {
            val peer = open()
            Results(engine).use { results ->
                assertTrue(engine.send("慢慢写一篇长文📝"))
                val prompt = peer.expect("session/prompt")
                awaitOpen("running") { it.running }
                engine.deleteSessions(listOf(EngineHarness.SID, x))
                peer.ok(closeAndDelete(peer, x))
                // 轮到在跑的那个：先停这一轮，等它收尾再关、再删
                assertEquals(EngineHarness.SID, peer.expect("session/cancel").getJSONObject("params").getString("sessionId"))
                peer.result(prompt.get("id"), json("""{"stopReason":"cancelled"}"""))
                peer.ok(closeAndDelete(peer, EngineHarness.SID))
                val new = peer.expect("session/new")
                peer.result(new.get("id"), JSONObject().put("sessionId", "fresh").put("configOptions", EngineHarness.OPTIONS))
                // 这一轮结束时、整批删完时各取一次列表
                val r = answerListsUntil(peer, results)
                assertEquals(setOf(x, EngineHarness.SID), r.done)
                val idle = await("nothing running", read = { engine.activity.value }) { m -> m.values.none { it.busy } }
                assertTrue(idle.isEmpty() || idle.values.none { it.busy })
            }
        }
    }

    @Test
    fun moreAddedWhileDeletingJoinTheSameBatch() = harness { h ->
        run {
            val peer = open()
            Results(engine).use { results ->
                engine.deleteSessions(listOf(x))
                val del = closeAndDelete(peer, x)
                // 还在删 x 的时候又点了删 y（以及重复的 x）：接在后面，同一批交结果
                engine.deleteSessions(listOf(x, y))
                await("queued", read = { engine.removal.value }) { it?.ids == listOf(x, y) }
                peer.ok(del)
                peer.ok(closeAndDelete(peer, y))
                listOnceThenQuiet(peer)
                assertEquals(setOf(x, y), results.next().done)
            }
        }
    }

    @Test
    fun whenTheCoreGoesAwayHalfwayTheRestAreKeptAndSayWhy() = harness { h ->
        run {
            val peer = open()
            Results(engine).use { results ->
                engine.deleteSessions(listOf(x, y))
                closeAndDelete(peer, x)
                // 删 x 的时候核心没了：x、y 都没删成，原因是 null（界面写「核心退出了」）；不再取列表
                peer.hangUp()
                val r = results.next()
                assertEquals(emptySet<String>(), r.done)
                assertEquals(mapOf<String, String?>(x to null, y to null), r.failed)
                assertNull(engine.removal.value)
            }
        }
    }
}
