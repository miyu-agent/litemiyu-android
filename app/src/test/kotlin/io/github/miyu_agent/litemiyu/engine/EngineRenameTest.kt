package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.acp.FakePeer
import io.github.miyu_agent.litemiyu.acp.Walk296
import io.github.miyu_agent.litemiyu.acp.json
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Collections

/** 会话改名（[Engine.rename]，docs/01「五、会话改名」）：对端照真核心 296f507 的抄录说话。 */
class EngineRenameTest {
    private val other = "01a24000-0000-7000-8000-00000000beef"

    /** 收下一个请求：session/list 照 [titles] 回（编号 → 标题）、接着收，交回第一个别的请求。 */
    private fun skipLists(peer: FakePeer, titles: Map<String, String?> = emptyMap()): JSONObject {
        while (true) {
            val m = peer.next()
            if (m.optString("method") != "session/list") return m
            val list = JSONArray()
            for ((id, t) in titles) list.put(JSONObject().put("sessionId", id).put("cwd", EngineHarness.WORK).put("title", t ?: JSONObject.NULL))
            peer.result(m.get("id"), JSONObject().put("sessions", list))
        }
    }

    private fun withNotes(h: EngineHarness, body: (MutableList<RenameNote>) -> Unit) {
        val notes = Collections.synchronizedList(mutableListOf<RenameNote>())
        val scope = CoroutineScope(Dispatchers.Default)
        scope.launch { h.engine.renameNotes.collect { notes += it } }
        Thread.sleep(100)
        try {
            body(notes)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun ownTitleIsSentAndTheTopBarFollows() = harness { h ->
        extraCaps = mapOf("rename" to 1)
        run {
            val peer = open()
            withNotes(h) { notes ->
                engine.rename(EngineHarness.SID, Retitle.To("旅行计划🧳"))
                val r = skipLists(peer)
                assertEquals("_litemiyu/session/rename", r.getString("method"))
                assertEquals("旅行计划🧳", r.getJSONObject("params").getString("title"))
                peer.update("""{"sessionUpdate":"session_info_update","title":"旅行计划🧳"}""")
                peer.answer(r, Walk296.rename("rename"))
                val list = peer.expect("session/list")
                peer.result(list.get("id"), JSONObject().put("sessions", JSONArray().put(
                    JSONObject().put("sessionId", EngineHarness.SID).put("cwd", EngineHarness.WORK).put("title", "旅行计划🧳"))))
                awaitOpen("title") { it.title == "旅行计划🧳" }
                await("note", read = { notes.toList() }, ok = { l: List<RenameNote> -> RenameNote.Done(EngineHarness.SID, "旅行计划🧳") in l })
                peer.expectNothing()
            }
        }
    }

    @Test
    fun clearedTitleGoesBackToTheFirstMessage() = harness { h ->
        extraCaps = mapOf("rename" to 1)
        run {
            val peer = open()
            withNotes(h) { notes ->
                engine.rename(EngineHarness.SID, Retitle.Clear)
                val r = peer.expect("_litemiyu/session/rename")
                assertTrue(r.getJSONObject("params").isNull("title"))
                peer.update("""{"sessionUpdate":"session_info_update","title":null}""")
                peer.answer(r, Walk296.rename("rename-remove"))
                val list = peer.expect("session/list")
                peer.result(list.get("id"), JSONObject().put("sessions", JSONArray().put(
                    JSONObject().put("sessionId", EngineHarness.SID).put("cwd", EngineHarness.WORK).put("title", "第一句话🙂"))))
                awaitOpen("title from the first line") { it.title == "第一句话🙂" }
                await("note", read = { notes.toList() }, ok = { l: List<RenameNote> -> RenameNote.Done(EngineHarness.SID, null) in l })
            }
        }
    }

    @Test
    fun renameWhileRunningWaitsForTheTurnAndGoesBeforeQueuedMessages() = harness { h ->
        extraCaps = mapOf("rename" to 1)
        run {
            val peer = open()
            withNotes(h) { notes ->
                assertTrue(engine.send("慢慢说"))
                val prompt = peer.expect("session/prompt")
                awaitOpen("running") { it.running }
                engine.rename(EngineHarness.SID, Retitle.To("新名字🙂"))
                assertTrue(engine.send("第二句"))
                peer.expectNothing()
                await("queued note", read = { notes.toList() }, ok = { l: List<RenameNote> -> RenameNote.Queued(EngineHarness.SID) in l })
                peer.result(prompt.get("id"), json("""{"stopReason":"end_turn"}"""))
                // 这一轮完了：先改名，再发排着的那一句
                val r = skipLists(peer)
                assertEquals("_litemiyu/session/rename", r.getString("method"))
                peer.result(r.get("id"), JSONObject().put("title", "新名字🙂"))
                val second = skipLists(peer, mapOf(EngineHarness.SID to "新名字🙂"))
                assertEquals("session/prompt", second.getString("method"))
                assertEquals("第二句", second.getJSONObject("params").getJSONArray("prompt").getJSONObject(0).getString("text"))
                await("done note", read = { notes.toList() }, ok = { l: List<RenameNote> -> RenameNote.Done(EngineHarness.SID, "新名字🙂") in l })
            }
        }
    }

    @Test
    fun aListedSessionIsResumedRenamedAndClosed() = harness { h ->
        extraCaps = mapOf("rename" to 1)
        sessionList = JSONArray().put(JSONObject().put("sessionId", other).put("cwd", EngineHarness.OTHER).put("title", "以前的会话"))
        run {
            val peer = open()
            engine.rename(other, Retitle.To("改过的🚀"))
            val resume = skipLists(peer)
            assertEquals("session/resume", resume.getString("method"))
            assertEquals(other, resume.getJSONObject("params").getString("sessionId"))
            assertEquals(EngineHarness.OTHER, resume.getJSONObject("params").getString("cwd"))
            peer.result(resume.get("id"), JSONObject().put("configOptions", EngineHarness.OPTIONS))
            val r = skipLists(peer)
            assertEquals(other, r.getJSONObject("params").getString("sessionId"))
            peer.update("""{"sessionUpdate":"session_info_update","title":"改过的🚀"}""", sid = other)
            peer.result(r.get("id"), JSONObject().put("title", "改过的🚀"))
            val close = skipLists(peer)
            assertEquals("session/close", close.getString("method"))
            assertEquals(other, close.getJSONObject("params").getString("sessionId"))
            peer.result(close.get("id"), JSONObject())
            val list = peer.expect("session/list")
            peer.result(list.get("id"), JSONObject().put("sessions", JSONArray().put(JSONObject().put("sessionId", other).put("cwd", EngineHarness.OTHER).put("title", "改过的🚀"))))
            await("list", read = { engine.sessions.value }) { it.any { s -> s.title == "改过的🚀" } }
            // 只为改名接上的会话不留在内存里（看它时照编号载入）
            await("not kept", read = { h.engine.chats.containsKey(other) }, ok = { kept: Boolean -> !kept })
        }
    }

    @Test
    fun messagesWaitWhileTheAiWritesATitle() = harness { h ->
        extraCaps = mapOf("rename" to 1)
        run {
            val peer = open()
            withNotes(h) { notes ->
                engine.rename(EngineHarness.SID, Retitle.Ai)
                val r = peer.expect("_litemiyu/session/rename")
                assertEquals(true, r.getJSONObject("params").getBoolean("ai"))
                await("working", read = { notes.toList() }, ok = { l: List<RenameNote> -> RenameNote.Working(EngineHarness.SID) in l })
                // 起名时核心也算在忙：这时说的话排着，不发（发了核心回「还在忙」）
                assertTrue(engine.send("等一下"))
                peer.expectNothing()
                peer.answer(r, Walk296.rename("rename-ai"))
                val prompt = skipLists(peer, mapOf(EngineHarness.SID to "收到🙂 Assistant: 收"))
                assertEquals("session/prompt", prompt.getString("method"))
            }
        }
    }

    @Test
    fun anOldCoreGetsNoRenameRequest() = harness { h ->
        run {
            val peer = open()
            engine.rename(EngineHarness.SID, Retitle.To("x"))
            peer.expectNothing()
        }
    }
}
