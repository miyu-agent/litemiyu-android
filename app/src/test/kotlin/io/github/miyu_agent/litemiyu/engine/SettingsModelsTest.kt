package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.acp.ModelChange
import io.github.miyu_agent.litemiyu.acp.Patch
import io.github.miyu_agent.litemiyu.acp.Walk296
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 设置页那一半 Engine 的模型这一层（[SettingsHub.addModel]、[SettingsHub.updateModel]、[SettingsHub.removeModel]），对端照真核心 296f507 的抄录说话。 */
class SettingsModelsTest {
    /** 改完以后的重读：列表里就是核心回的那一家。 */
    private fun listOf(recorded: JSONObject): JSONObject = JSONObject().put("result",
        JSONObject().put("providers", JSONArray().put(recorded.getJSONObject("result"))).put("chat", "fake/m1").put("vision", JSONObject.NULL).put("broken", JSONObject.NULL))

    @Test
    fun addedModelIsVisibleAndTheSessionsGoStale() = harness { h ->
        run {
            val peer = open(Walk296.models("providers-list").getJSONObject("result"))
            val hub = h.engine.settings
            hub.addModel(ModelChange("fake", "组织/我的模型🚀", window = Patch.Set("64k")))
            peer.answer(peer.expect("_litemiyu/models/add"), Walk296.models("models-add"))
            awaitSettings("busy") { it.busy == Busy(Op.MODEL, "fake/组织/我的模型🚀") || it.note != null }
            peer.answer(peer.expect("_litemiyu/providers/list"), listOf(Walk296.models("models-add")))
            val s = awaitSettings("saved") { it.note is Note.ModelSaved && it.busy == null }
            val n = s.note as Note.ModelSaved
            assertTrue(n.added)
            assertTrue(n.visible)
            assertEquals(2, s.providers!!.providers.single().models.size)
            assertTrue("开着的会话要重接才用上新的资料", h.engine.view.stale)
        }
    }

    @Test
    fun refusedFieldIsKeptForThePage() = harness { h ->
        run {
            val peer = open(Walk296.models("providers-list").getJSONObject("result"))
            h.engine.settings.addModel(ModelChange("fake", "组织/我的模型🚀"))
            peer.answer(peer.expect("_litemiyu/models/add"), Walk296.models("models-add-taken"))
            val s = awaitSettings("failed") { it.note is Note.Failed && it.busy == null }
            assertEquals(Note.Failed(Op.MODEL, "fake/组织/我的模型🚀", "组织/我的模型🚀 已存在", field = "model"), s.note)
        }
    }

    @Test
    fun addedToAReportedProviderIsSavedButNotVisible() = harness { h ->
        run {
            val peer = open(Walk296.models("providers-list").getJSONObject("result"))
            h.engine.settings.addModel(ModelChange("fake", "手加的🙈"))
            peer.answer(peer.expect("_litemiyu/models/add"), Walk296.models("models-add-hidden"))
            peer.answer(peer.expect("_litemiyu/providers/list"), listOf(Walk296.models("models-add-hidden")))
            val n = awaitSettings("saved") { it.note is Note.ModelSaved && it.busy == null }.note as Note.ModelSaved
            assertFalse(n.visible)
            assertTrue(n.provider.reported)
        }
    }

    @Test
    fun resetSendsNullAndRemoveIsReported() = harness { h ->
        run {
            val peer = open(Walk296.models("providers-list").getJSONObject("result"))
            val hub = h.engine.settings
            hub.updateModel(ModelChange("fake", "组织/我的模型🚀", temperature = Patch.Clear))
            val upd = peer.expect("_litemiyu/models/update")
            assertTrue(upd.getJSONObject("params").isNull("temperature"))
            peer.answer(upd, Walk296.models("models-reset-null"))
            peer.answer(peer.expect("_litemiyu/providers/list"), listOf(Walk296.models("models-reset-null")))
            awaitSettings("updated") { (it.note as? Note.ModelSaved)?.added == false && it.busy == null }

            hub.removeModel("fake", "组织/我的模型🚀")
            peer.answer(peer.expect("_litemiyu/models/remove"), Walk296.models("models-remove-m1-ok"))
            peer.answer(peer.expect("_litemiyu/providers/list"), listOf(Walk296.models("models-remove-m1-ok")))
            val s = awaitSettings("removed") { it.note is Note.ModelRemoved && it.busy == null }
            assertFalse(s.providers!!.providers.single().models.any { it.id == "组织/我的模型🚀" })
        }
    }

    /** 删的手动加的模型正好是默认的对话模型：连带清掉（同删一家）；看图模型不是它，不动。 */
    @Test
    fun removingTheDefaultModelClearsTheDefault() = harness { h ->
        run {
            val peer = open(Walk296.models("providers-list").getJSONObject("result"))
            val hub = h.engine.settings
            hub.removeModel("fake", "组织/我的模型🚀")
            peer.answer(peer.expect("_litemiyu/models/remove"), Walk296.models("models-remove-m1-ok"))
            val listed = listOf(Walk296.models("models-remove-m1-ok"))
            listed.getJSONObject("result").put("chat", "fake/组织/我的模型🚀").put("vision", "fake/m1")
            peer.answer(peer.expect("_litemiyu/providers/list"), listed)
            val clear = peer.expect("_litemiyu/models/default")
            assertTrue(clear.getJSONObject("params").isNull("chat"))
            assertFalse(clear.getJSONObject("params").has("vision"))
            peer.result(clear.get("id"), JSONObject().put("chat", JSONObject.NULL).put("vision", "fake/m1"))
            val after = listOf(Walk296.models("models-remove-m1-ok"))
            after.getJSONObject("result").put("chat", JSONObject.NULL).put("vision", "fake/m1")
            peer.answer(peer.expect("_litemiyu/providers/list"), after)
            val s = awaitSettings("removed") { it.note is Note.ModelRemoved && it.busy == null }
            assertEquals(null, s.providers!!.chat)
            assertEquals("fake/m1", s.providers.vision)
            // 应用清掉的照核心的 cleared 记下
            assertEquals(listOf(Cleared.CHAT), (s.note as Note.ModelRemoved).cleared)
        }
    }

    /** 握手里有 cleared 的核心：删的模型是默认的，核心自己清、回答带 cleared，应用照它记、不再调 models/default（docs/01 第三十三节）。 */
    @Test
    fun aCoreThatClearsSaysWhatItClearedWhenTheDefaultModelIsRemoved() = harness { h ->
        extraCaps = mapOf("cleared" to 1)
        run {
            val peer = open(Walk296.models("providers-list").getJSONObject("result"))
            val hub = h.engine.settings
            hub.removeModel("fake", "组织/我的模型🚀")
            val answered = JSONObject(Walk296.models("models-remove-m1-ok").toString())
            answered.getJSONObject("result").put("cleared", JSONArray().put("models.chat").put("models.normal"))
            peer.answer(peer.expect("_litemiyu/models/remove"), answered)
            val listed = listOf(Walk296.models("models-remove-m1-ok"))
            listed.getJSONObject("result").put("chat", JSONObject.NULL).put("vision", "fake/m1")
            peer.answer(peer.expect("_litemiyu/providers/list"), listed)
            val s = awaitSettings("removed") { it.note is Note.ModelRemoved && it.busy == null }
            val n = s.note as Note.ModelRemoved
            assertEquals(listOf(Cleared.CHAT, Cleared.NORMAL), n.cleared)
            assertEquals("fake", n.provider.id)
            peer.expectNothing()
        }
    }

    @Test
    fun afterEditingAModelAnIdleSessionWithContentReattachesOnReturn() = harness { h ->
        run {
            val peer = open(Walk296.models("providers-list").getJSONObject("result"))
            engine.send("你好🙂")
            val prompt = peer.expect("session/prompt")
            peer.update("""{"sessionUpdate":"agent_message_chunk","content":{"type":"text","text":"在。"}}""")
            peer.result(prompt.get("id"), io.github.miyu_agent.litemiyu.acp.json("""{"stopReason":"end_turn"}"""))
            awaitOpen("done") { !it.running && it.items.isNotEmpty() }
            engine.settings.updateModel(ModelChange("fake", "m1", window = Patch.Set("200k")))
            peer.answer(peer.expect("_litemiyu/models/update"), Walk296.models("models-update"))
            peer.answer(peer.expect("_litemiyu/providers/list"), listOf(Walk296.models("models-update")))
            awaitSettings("saved") { it.note is Note.ModelSaved && it.busy == null }
            engine.backToChat()
            // 当场重接（不等下一句话）：核心照新的配置重开这个会话，接着报的用量里窗口是新的
            peer.result(peer.expect("session/close").get("id"), JSONObject())
            val resume = peer.expect("session/resume")
            assertEquals(EngineHarness.SID, resume.getJSONObject("params").getString("sessionId"))
            peer.result(resume.get("id"), JSONObject().put("configOptions", EngineHarness.OPTIONS))
            await("reattached", read = { h.engine.view.stale }) { !it }
            assertEquals(EngineHarness.SID, engine.open.value.sessionId)
            assertTrue(engine.open.value.items.isNotEmpty())
        }
    }

    @Test
    fun onModelsTwoNothingIsHiddenAndTheOldNoteIsOff() = harness { h ->
        extraCaps = mapOf("models" to 2)
        run {
            val peer = open(io.github.miyu_agent.litemiyu.acp.Walk16.custom("providers-list").getJSONObject("result"))
            val s0 = awaitSettings("caps") { it.modelsVersion == 2 }
            assertFalse(s0.customHidden)
            h.engine.settings.addModel(ModelChange("fakevendor", "组织/我的模型🚀"))
            peer.answer(peer.expect("_litemiyu/models/add"), io.github.miyu_agent.litemiyu.acp.Walk16.custom("models-add"))
            peer.answer(peer.expect("_litemiyu/providers/list"), io.github.miyu_agent.litemiyu.acp.Walk16.custom("providers-list"))
            val n = awaitSettings("saved") { it.note is Note.ModelSaved && it.busy == null }.note as Note.ModelSaved
            assertTrue(n.visible)
        }
    }
}
