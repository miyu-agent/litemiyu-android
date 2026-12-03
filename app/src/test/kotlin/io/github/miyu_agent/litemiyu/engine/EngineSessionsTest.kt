package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.acp.NewProvider
import io.github.miyu_agent.litemiyu.acp.Secret
import io.github.miyu_agent.litemiyu.acp.SessionInfo
import io.github.miyu_agent.litemiyu.acp.json
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 会话抽屉要的 Engine：列表、切换（载入时不一段一段交出去）、删除；改了设置回到对话页时换掉空的会话。 */
class EngineSessionsTest {
    private val other = SessionInfo("01a23800-0000-7000-8000-000000000002", "/data/data/pkg/files/other", "另一个会话🙂", "2026-12-02T17:42:27.21Z")

    @Test
    fun refreshListsTheSessions() = harness { h ->
        run {
            val peer = open()
            sessionList = JSONArray().put(info(other)).put(JSONObject().put("sessionId", EngineHarness.SID).put("cwd", EngineHarness.WORK))
            engine.refreshSessions()
            peer.expect("session/list").let { peer.result(it.get("id"), JSONObject().put("sessions", sessionList)) }
            val list = await("listed", read = { engine.sessions.value }) { it.size == 2 }
            assertEquals("另一个会话🙂", list[0].title)
            assertEquals(1796233347000L, Times.parse(list[0].updatedAt))
        }
    }

    @Test
    fun switchingLoadsTheOtherSessionAndPublishesTheHistoryOnceItIsReplayed() = harness { h ->
        run {
            val peer = open()
            assertTrue(engine.switchTo(other))
            val close = peer.expect("session/close")
            assertEquals(EngineHarness.SID, close.getJSONObject("params").getString("sessionId"))
            peer.result(close.get("id"), JSONObject())
            // 一句话都没说过的会话离开时删掉。
            val del = peer.expect("session/delete")
            assertEquals(EngineHarness.SID, del.getJSONObject("params").getString("sessionId"))
            peer.result(del.get("id"), JSONObject())
            val load = peer.expect("session/load")
            assertEquals(other.sessionId, load.getJSONObject("params").getString("sessionId"))
            assertEquals(other.cwd, load.getJSONObject("params").getString("cwd"))
            awaitOpen("replaying") { it.replaying && it.sessionId == other.sessionId }
            for (k in 0 until 200) {
                peer.update("""{"sessionUpdate":"user_message_chunk","content":{"type":"text","text":"第 $k 句"}}""", other.sessionId)
                peer.update("""{"sessionUpdate":"agent_message_chunk","content":{"type":"text","text":"答 $k"}}""", other.sessionId)
            }
            Thread.sleep(200)
            // 重放没完：界面上是「正在载入」，不一段一段排版。
            assertTrue(engine.open.value.items.isEmpty())
            peer.result(load.get("id"), JSONObject().put("configOptions", EngineHarness.OPTIONS))
            val s = awaitOpen("loaded") { !it.replaying && it.items.size == 400 && it.status == SessionStatus.Open }
            assertEquals(SessionStatus.Open, s.status)
            assertEquals("第 0 句", (s.items[0] as ChatItem.User).text)
        }
    }

    @Test
    fun startingAgainReusesTheLastSessionWhileItIsStillEmpty() = harness { h ->
        run {
            val peer = io.github.miyu_agent.litemiyu.acp.FakePeer()
            queue(peer)
            engine.start()
            peer.expect("initialize").let { init ->
                peer.result(init.get("id"), json("""{"protocolVersion":1,"agentCapabilities":{},"authMethods":[]}"""))
            }
            val list = peer.expect("session/list")
            // 说过话的、别的目录下的空会话、上次被系统结束没来得及删的空会话（没有标题）：用最后那个。
            peer.result(list.get("id"), JSONObject().put("sessions", JSONArray()
                .put(info(other))
                .put(JSONObject().put("sessionId", "elsewhere").put("cwd", EngineHarness.OTHER))
                .put(JSONObject().put("sessionId", "empty-one").put("cwd", EngineHarness.WORK))))
            val load = peer.expect("session/load")
            assertEquals("empty-one", load.getJSONObject("params").getString("sessionId"))
            peer.result(load.get("id"), JSONObject().put("configOptions", EngineHarness.OPTIONS))
            awaitOpen("reused") { it.sessionId == "empty-one" && it.status == SessionStatus.Open && !it.replaying }
            assertEquals(3, engine.sessions.value.size)
        }
    }

    @Test
    fun startingAgainGoesBackToTheSessionLastLookedAt() = harness { h ->
        run {
            val peer = io.github.miyu_agent.litemiyu.acp.FakePeer()
            queue(peer)
            // 上次看的是说过话的「另一个会话🙂」（在别的目录）：回到它，不接着用空的、不另建
            engine.start(other.sessionId)
            peer.expect("initialize").let { init ->
                peer.result(init.get("id"), json("""{"protocolVersion":1,"agentCapabilities":{},"authMethods":[]}"""))
            }
            val list = peer.expect("session/list")
            peer.result(list.get("id"), JSONObject().put("sessions", JSONArray()
                .put(JSONObject().put("sessionId", "empty-one").put("cwd", EngineHarness.WORK))
                .put(info(other))))
            val load = peer.expect("session/load")
            assertEquals(other.sessionId, load.getJSONObject("params").getString("sessionId"))
            assertEquals(other.cwd, load.getJSONObject("params").getString("cwd"))
            // 载入完以前就是它在「正在载入」，不先出一个空的新会话
            assertEquals(other.sessionId, engine.open.value.sessionId)
            assertTrue(engine.open.value.replaying)
            peer.result(load.get("id"), JSONObject().put("configOptions", EngineHarness.OPTIONS))
            val s = awaitOpen("back") { it.sessionId == other.sessionId && it.status == SessionStatus.Open && !it.replaying }
            assertEquals("另一个会话🙂", s.title)
            peer.expect("session/list").let { peer.result(it.get("id"), JSONObject().put("sessions", JSONArray().put(info(other)))) }
            peer.expectNothing(300)
        }
    }

    @Test
    fun startingAgainOpensANewOneWhenTheLastSessionIsGone() = harness { h ->
        run {
            val peer = io.github.miyu_agent.litemiyu.acp.FakePeer()
            queue(peer)
            engine.start("deleted-elsewhere")
            peer.expect("initialize").let { init ->
                peer.result(init.get("id"), json("""{"protocolVersion":1,"agentCapabilities":{},"authMethods":[]}"""))
            }
            // 列表里没有它了：照没记着的（这里没有空会话，开新的）
            peer.expect("session/list").let { peer.result(it.get("id"), JSONObject().put("sessions", JSONArray().put(info(other)))) }
            val created = peer.expect("session/new")
            peer.result(created.get("id"), JSONObject().put("sessionId", "fresh").put("configOptions", EngineHarness.OPTIONS))
            awaitOpen("fresh") { it.sessionId == "fresh" && it.status == SessionStatus.Open }
        }
    }

    @Test
    fun startingAgainOpensANewOneWhenTheCoreSaysTheLastSessionIsMissing() = harness { h ->
        run {
            val peer = io.github.miyu_agent.litemiyu.acp.FakePeer()
            queue(peer)
            engine.start(other.sessionId)
            peer.expect("initialize").let { init ->
                peer.result(init.get("id"), json("""{"protocolVersion":1,"agentCapabilities":{},"authMethods":[]}"""))
            }
            peer.expect("session/list").let { peer.result(it.get("id"), JSONObject().put("sessions", JSONArray().put(info(other)))) }
            val load = peer.expect("session/load")
            peer.error(load.get("id"), io.github.miyu_agent.litemiyu.acp.RpcException.NOT_FOUND, "没有这个会话")
            val created = peer.expect("session/new")
            peer.result(created.get("id"), JSONObject().put("sessionId", "fresh").put("configOptions", EngineHarness.OPTIONS))
            awaitOpen("fresh") { it.sessionId == "fresh" && it.status == SessionStatus.Open }
        }
    }

    @Test
    fun switchingWhileATurnIsRunningLeavesItRunning() = harness { h ->
        run {
            val peer = open()
            assertTrue(engine.send("慢慢说"))
            peer.expect("session/prompt")
            awaitOpen("running") { it.running }
            // 能切：不拦、不停那一轮、不关那个会话，直接载入另一个
            assertTrue(engine.switchTo(other))
            val load = peer.expect("session/load")
            assertEquals(other.sessionId, load.getJSONObject("params").getString("sessionId"))
        }
    }

    @Test
    fun deletingTheCurrentSessionClosesItAndOpensANewOne() = harness { h ->
        run {
            val peer = open()
            engine.deleteSession(EngineHarness.SID)
            peer.expect("session/close").let { peer.result(it.get("id"), JSONObject()) }
            val del = peer.expect("session/delete")
            assertEquals(EngineHarness.SID, del.getJSONObject("params").getString("sessionId"))
            peer.result(del.get("id"), JSONObject())
            val new = peer.expect("session/new")
            peer.result(new.get("id"), JSONObject().put("sessionId", "new-one").put("configOptions", EngineHarness.OPTIONS))
            awaitOpen("new") { it.sessionId == "new-one" && it.status == SessionStatus.Open }
            peer.expect("session/list").let { peer.result(it.get("id"), JSONObject().put("sessions", JSONArray())) }
        }
    }

    @Test
    fun deletingAnotherSessionLeavesTheCurrentOneAlone() = harness { h ->
        run {
            val peer = open()
            engine.deleteSession(other.sessionId)
            peer.expect("session/close").let { peer.result(it.get("id"), JSONObject()) }
            val del = peer.expect("session/delete")
            assertEquals(other.sessionId, del.getJSONObject("params").getString("sessionId"))
            // 别处开着的回 -32603：照样重取列表，当前会话不动。
            peer.error(del.get("id"), -32603, "session is open elsewhere")
            peer.expect("session/list").let { peer.result(it.get("id"), JSONObject().put("sessions", JSONArray().put(info(other)))) }
            assertEquals(EngineHarness.SID, engine.open.value.sessionId)
            assertTrue(logs.any { it.contains("session/delete failed") })
        }
    }

    @Test
    fun aTypedWorkDirIsResolved() = harness { h ->
        run {
            val peer = open()
            engine.newSession(EngineHarness.LINKED)
            peer.expect("session/close").let { peer.result(it.get("id"), JSONObject()) }
            peer.expect("session/delete").let { peer.result(it.get("id"), JSONObject()) }
            val new = peer.expect("session/new")
            assertEquals(EngineHarness.OTHER, new.getJSONObject("params").getString("cwd"))
        }
    }

    @Test
    fun newSessionOnAnEmptyOneDoesNothingButAfterTalkingItLeavesTheOldOneAlone() = harness { h ->
        run {
            val peer = open()
            engine.newSession()
            peer.expectNothing()
            engine.send("你好")
            val prompt = peer.expect("session/prompt")
            peer.result(prompt.get("id"), json("""{"stopReason":"end_turn"}"""))
            awaitOpen("done") { !it.running }
            engine.newSession()
            // 说过话的不关、不删（留着，切回去还在）。
            val new = peer.expect("session/new")
            peer.result(new.get("id"), JSONObject().put("sessionId", "second").put("configOptions", EngineHarness.OPTIONS))
            awaitOpen("second") { it.sessionId == "second" }
        }
    }

    @Test
    fun backToChatAfterAChangeReplacesAnEmptySession() = harness { h ->
        run {
            val peer = open()
            // 没改过设置：什么都不做。
            engine.backToChat()
            peer.expectNothing()
            engine.settings.add(NewProvider.Custom(baseUrl = "http://127.0.0.1:18961/v1", key = Secret("sk-made-up")))
            peer.answer(peer.expect("_litemiyu/providers/add"), Walk.record("walk", "providers_add-ok"))
            peer.answer(peer.expect("_litemiyu/providers/list"), Walk.record("walk", "providers_list-three"))
            awaitSettings("added") { it.busy == null }
            engine.backToChat()
            peer.expect("session/close").let { peer.result(it.get("id"), JSONObject()) }
            peer.expect("session/delete").let { peer.result(it.get("id"), JSONObject()) }
            val new = peer.expect("session/new")
            peer.result(new.get("id"), JSONObject().put("sessionId", "fresh").put("configOptions", EngineHarness.OPTIONS))
            awaitOpen("fresh") { it.sessionId == "fresh" }
            // 问过一次就清掉。
            engine.backToChat()
            peer.expectNothing()
        }
    }

    @Test
    fun backToChatKeepsASessionWithContent() = harness { h ->
        run {
            val peer = open()
            engine.send("你好")
            val prompt = peer.expect("session/prompt")
            peer.update("""{"sessionUpdate":"agent_message_chunk","content":{"type":"text","text":"在。"}}""")
            peer.result(prompt.get("id"), json("""{"stopReason":"end_turn"}"""))
            awaitOpen("done") { !it.running && it.items.isNotEmpty() }
            engine.settings.setDefaults(chat = io.github.miyu_agent.litemiyu.acp.Patch.Set("custom/m1"))
            peer.answer(peer.expect("_litemiyu/models/default"), Walk.record("walk", "models_default-chat"))
            peer.answer(peer.expect("_litemiyu/providers/list"), Walk.record("walk", "providers_list-three"))
            awaitSettings("set") { it.busy == null }
            engine.backToChat()
            peer.expectNothing()
            assertEquals(EngineHarness.SID, engine.open.value.sessionId)
        }
    }

    @Test
    fun noModelThenConfiguredOpensAWorkingSession() = harness { h ->
        run {
            val peer = FakePeerStart.withoutModel(h)
            assertTrue(engine.open.value.status is SessionStatus.NoModel)
            engine.settings.add(NewProvider.Custom(baseUrl = "http://127.0.0.1:18961/v1", key = Secret("sk-made-up")), connect = true)
            peer.answer(peer.expect("_litemiyu/providers/add"), Walk.record("walk", "providers_add-ok"))
            peer.answer(peer.expect("_litemiyu/providers/list"), Walk.record("walk", "providers_list-three"))
            peer.answer(peer.expect("_litemiyu/providers/test"), Walk.record("walk", "providers_test-ok"))
            peer.answer(peer.expect("_litemiyu/providers/list"), Walk.record("walk", "providers_list-three"))
            awaitSettings("connected") { it.note is Note.Connected && it.busy == null }
            // 人在列表里选了默认的对话模型（B-7 起不替人设）。
            engine.settings.setDefaults(chat = io.github.miyu_agent.litemiyu.acp.Patch.Set("custom/m1"))
            peer.answer(peer.expect("_litemiyu/models/default"), Walk.record("walk", "models_default-chat"))
            peer.answer(peer.expect("_litemiyu/providers/list"), Walk.record("walk", "providers_list-three"))
            awaitSettings("default set") { it.busy == null && it.opsDone >= 2 }
            engine.backToChat()
            val new = peer.expect("session/new")
            peer.result(new.get("id"), JSONObject().put("sessionId", "works").put("configOptions", EngineHarness.OPTIONS))
            val s = awaitOpen("works") { it.status == SessionStatus.Open }
            assertEquals("m1", s.modelOption?.name)
            assertNull(s.error)
        }
    }

    private fun info(s: SessionInfo) =
        JSONObject().put("sessionId", s.sessionId).put("cwd", s.cwd).put("title", s.title).put("updatedAt", s.updatedAt)
}

/** 起一个没有模型的核心：session/new 回 -32603（模拟器上真核心没有配置时的回答）。 */
private object FakePeerStart {
    fun withoutModel(h: EngineHarness): io.github.miyu_agent.litemiyu.acp.FakePeer = with(h) {
        val peer = io.github.miyu_agent.litemiyu.acp.FakePeer()
        h.queue(peer)
        engine.start()
        val init = peer.expect("initialize")
        peer.result(init.get("id"), json("""{"protocolVersion":1,"agentCapabilities":{"loadSession":true,"_meta":{"litemiyu":{"settings":1}}},
            "agentInfo":{"name":"litemiyu","version":"2026.11.2"},"authMethods":[]}"""))
        var opened = false
        var listed = false
        while (!opened || !listed) {
            val m = peer.next()
            when (m.optString("method")) {
                "_litemiyu/providers/list" -> peer.answer(m, Walk.record("walk", "providers_list-empty")).also { listed = true }
                "session/list" -> peer.result(m.get("id"), JSONObject().put("sessions", JSONArray()))
                "session/new" -> peer.error(m.get("id"), -32603, "没有可用的模型：请先配置供应商").also { opened = true }
                else -> throw AssertionError("unexpected $m")
            }
        }
        awaitOpen("no model") { it.status is SessionStatus.NoModel }
        awaitSettings("listed") { it.providers != null }
        assertTrue(engine.offerOnboarding(engine.settings.state.value))
        peer
    }
}
