package io.github.miyu_agent.litemiyu.engine

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlinx.coroutines.launch

/**
 * Engine 的分段载入（EnginePages.kt）接假对端：核心带 `history` 时 session/load 带 `replay`，行太少时当场往前取够再交给页面；游标失效原地重新载入；
 * 不带 `history` 的旧核心照旧整份载入、不带 `replay`。报文是帮手一百三十八在模拟器上录的真核心的收发（`resources/pages/r3.json`）。
 */
class EnginePagesTest {
    private val data = JSONObject(javaClass.getResourceAsStream("/pages/r3.json")!!.bufferedReader(Charsets.UTF_8).readText())
    private val other = "01a25b80-2687-7e28-88bd-08aff2c285b7"

    private fun EngineHarness.switchToOther(peer: io.github.miyu_agent.litemiyu.acp.FakePeer, replay: Boolean): JSONObject {
        sessionList = JSONArray().put(JSONObject().put("sessionId", other).put("cwd", EngineHarness.WORK).put("title", "长会话🙂"))
        engine.switchTo(other, EngineHarness.WORK)
        // 离开那个空的新会话：关掉、删掉
        var load = peer.next()
        while (load.optString("method") != "session/load") {
            val method = load.optString("method")
            if (method == "session/list") peer.result(load.get("id"), JSONObject().put("sessions", sessionList))
            else {
                assertTrue("没想到的 $load", method == "session/close" || method == "session/delete")
                peer.result(load.get("id"), JSONObject())
            }
            load = peer.next()
        }
        val meta = load.getJSONObject("params").optJSONObject("_meta")
        if (replay) {
            val r = meta!!.getJSONObject("litemiyu").getJSONObject("replay")
            assertEquals(PAGE_TURNS, r.getInt("turns"))
            assertEquals(PAGE_BYTES, r.getLong("maxBytes"))
        } else {
            assertNull("旧核心不带 replay", meta)
        }
        return load
    }

    private fun EngineHarness.replay(peer: io.github.miyu_agent.litemiyu.acp.FakePeer, key: String) {
        val ups = data.getJSONArray(key)
        for (i in 0 until ups.length()) peer.update(ups.getJSONObject(i).toString(), sid = other)
    }

    private fun result(history: JSONObject?): JSONObject {
        val r = JSONObject().put("configOptions", EngineHarness.OPTIONS)
        if (history != null) r.put("_meta", JSONObject().put("litemiyu", JSONObject().put("history", history)))
        return r
    }

    private fun shape(items: List<ChatItem>): List<String> = items.map {
        it.toString().replace(Regex("key=[^,)]*"), "key=").replace(Regex("id=[utfwnc]-?\\d[^,)]*"), "id=")
    }

    @Test
    fun aShortLatestPageIsFilledFromEarlierPagesBeforeItIsShown() = EngineHarness().use { h -> with(h) {
        h.extraCaps = mapOf("history" to 1)
        val peer = h.open()
        val load = h.switchToOther(peer, replay = true)
        h.replay(peer, "load")
        peer.result(load.get("id"), result(data.getJSONObject("loadHistory")))
        // 行太少（[MIN_ROWS]）：页面拿到以前一段段往前取到头
        val before = data.getJSONArray("before")
        var cursor = data.getJSONObject("loadHistory").getString("before")
        for (i in 0 until before.length()) {
            val m = peer.expect("_litemiyu/session/history")
            val p = m.getJSONObject("params")
            assertEquals(cursor, p.getString("before"))
            assertEquals(PAGE_TURNS, p.getInt("turns"))
            assertTrue("取完以前页面上还是在载入", h.engine.open.value.replaying || h.engine.open.value.sessionId != other)
            val page = before.getJSONObject(i)
            peer.result(m.get("id"), page)
            if (!page.getBoolean("more")) break
            cursor = page.getString("before")
        }
        val s = h.awaitOpen("loaded") { it.sessionId == other && !it.replaying && it.status == SessionStatus.Open }
        assertEquals(Older(more = false, loading = false, failed = null), s.older)
        // 和整份载入的一样
        val whole = Transcript { 0L }
        val ups = data.getJSONArray("whole")
        for (i in 0 until ups.length()) Updates.apply(io.github.miyu_agent.litemiyu.acp.SessionUpdate.parse(ups.getJSONObject(i)), whole, true, {}, { 0L })
        assertEquals(shape(whole.snapshot()), shape(s.items))
        assertEquals(s.items.size, s.items.map { it.key }.toSet().size)
    } }

    @Test
    fun aStaleCursorReloadsInPlaceWithTheTurnsInHandPlusAPage() = EngineHarness().use { h -> with(h) {
        h.extraCaps = mapOf("history" to 1, "restore" to 1)
        val peer = h.open()
        val load = h.switchToOther(peer, replay = true)
        h.replay(peer, "load")
        peer.result(load.get("id"), result(data.getJSONObject("loadHistory")))
        val m = peer.expect("_litemiyu/session/history")
        peer.error(
            m.get("id"), -32602, "这个会话变过了（撤回、压缩或者清空过），翻页的记号已经失效，请重新载入会话",
            JSONObject().put("reason", "stale_cursor"),
        )
        // 原地重新载入：手里的 2 轮加一段，多大都要
        val again = peer.expect("session/load")
        val r = again.getJSONObject("params").getJSONObject("_meta").getJSONObject("litemiyu").getJSONObject("replay")
        assertEquals(2 + PAGE_TURNS, r.getInt("turns"))
        assertEquals(RELOAD_BYTES, r.getLong("maxBytes"))
        h.replay(peer, "whole")
        peer.result(again.get("id"), result(JSONObject().put("before", "1.t2").put("more", false)))
        val s = h.awaitOpen("reloaded") { it.sessionId == other && !it.replaying && it.older?.more == false && it.items.size > 15 }
        assertFalse(s.reverting)
        assertEquals(s.items.size, s.items.map { it.key }.toSet().size)
    } }

    /**
     * 原地重新载入时核心一次最多给 [MAX_TURNS] 轮（帮手一百四十一）：手里比这次回来的还早的行从原来那一份接过来（同一个对象、同一个 key），
     * 原来那一份到头了这一份也到头，不再向核心要。这里整份接到头以后再重新载入、核心只回最近那一段（「load」），换上的那一份和原来逐行一样。
     */
    @Test
    fun aReloadKeepsTheOlderRowsTheCoreDidNotGiveBack() = EngineHarness().use { h -> with(h) {
        h.extraCaps = mapOf("history" to 1, "restore" to 1)
        val peer = h.open()
        val load = h.switchToOther(peer, replay = true)
        h.replay(peer, "load")
        peer.result(load.get("id"), result(data.getJSONObject("loadHistory")))
        val before = data.getJSONArray("before")
        for (i in 0 until before.length()) {
            val m = peer.expect("_litemiyu/session/history")
            val page = before.getJSONObject(i)
            peer.result(m.get("id"), page)
            if (!page.getBoolean("more")) break
        }
        val s0 = h.awaitOpen("loaded") { it.sessionId == other && !it.replaying && it.status == SessionStatus.Open && it.older?.more == false }
        val old = h.engine.view
        // 当作手里有 1500 轮（比核心一次给的多）
        old.paging!!.turns = 1500
        h.engine.scope.launch { h.engine.reloadPaged(h.engine.client!!, h.engine.view, other) }
        val again = peer.expect("session/load")
        val r = again.getJSONObject("params").getJSONObject("_meta").getJSONObject("litemiyu").getJSONObject("replay")
        assertEquals("核心一次最多给这么多", MAX_TURNS, r.getInt("turns"))
        // 核心只回最近那一段、说前面还有
        h.replay(peer, "load")
        peer.result(again.get("id"), result(data.getJSONObject("loadHistory")))
        val s = h.awaitOpen("reloaded") { it.sessionId == other && !it.replaying && !it.reverting && h.engine.view !== old }
        assertEquals("接过来的和原来逐行一样", shape(s0.items), shape(s.items))
        assertEquals(s0.items.map { it.key }, s.items.map { it.key })
        assertEquals(Older(more = false, loading = false, failed = null), s.older)
        // 原来那一份到头了：不再向核心要更早的
        peer.expectNothing()
    } }

    @Test
    fun theTurnOfARowIsReadFromItsKey() {
        assertEquals(12L, keyTurn("u12"))
        assertEquals(12L, keyTurn("t12.0"))
        assertEquals(-5L, keyTurn("n-5.1"))
        assertEquals(3000L, keyTurn("u3000.typed4"))
        assertNull(keyTurn("older"))
        assertNull(keyTurn(""))
    }

    @Test
    fun rowsBeforeStopsAtTheFirstTurnOfTheNewPage() {
        fun row(key: String): ChatItem = ChatItem.Woke(key, listOf("第 $key 行🙂"))
        val rows = listOf(row("n-1.0"), row("u1"), row("t1.0"), row("u2"), row("n-3.0"), row("u3"), row("t3.0"), row("u4"))
        // 新的一段从第 3 轮开始：它自己的开头那几行（-3）和以后的都不要
        assertEquals(listOf("n-1.0", "u1", "t1.0", "u2"), rowsBefore(rows, 3).map { it.key })
        assertEquals(rows, rowsBefore(rows, 9))
        assertEquals(emptyList<ChatItem>(), rowsBefore(rows, 1))
    }

    @Test
    fun anOldCoreLoadsTheWholeSessionWithoutReplay() = EngineHarness().use { h -> with(h) {
        val peer = h.open()
        val load = h.switchToOther(peer, replay = false)
        h.replay(peer, "whole")
        peer.result(load.get("id"), result(null))
        val s = h.awaitOpen("loaded") { it.sessionId == other && !it.replaying && it.status == SessionStatus.Open && it.items.isNotEmpty() }
        assertNull(s.older)
        peer.expectNothing()
    } }
}
