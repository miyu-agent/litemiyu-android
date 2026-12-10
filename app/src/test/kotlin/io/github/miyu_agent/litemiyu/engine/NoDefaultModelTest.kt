package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.acp.ConfigOption
import io.github.miyu_agent.litemiyu.acp.Provider
import io.github.miyu_agent.litemiyu.acp.ProviderList
import io.github.miyu_agent.litemiyu.acp.SessionUpdate
import io.github.miyu_agent.litemiyu.acp.WalkDp1
import io.github.miyu_agent.litemiyu.acp.json
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 没有默认模型时的会话（核心 e83b205 起，docs/01 第三十四节）：开得了，模型那一项是核心给的「未设置模型」；不换就发话照出错的一轮画核心的原话，
 * 出错那一行给一步去换模型（[NoModelFix]）；换了照常说。没有模型时 `usage_update` 的 `size` 是 0：上下文的圆环不画、不除零。
 * 假对端回的是核心 e83b205 的抄录（[WalkDp1]）。
 */
class NoDefaultModelTest {
    private fun options(tag: String): JSONArray = WalkDp1.response(tag).getJSONObject("result").getJSONArray("configOptions")

    @Test
    fun aSessionWithoutADefaultOpensSaysWhyAndTalksAfterSwitching() = harness { h ->
        extraCaps = mapOf("cleared" to 1, "usage" to 1)
        newSessionOptions = options("new-B")
        run {
            val peer = open()
            val s0 = engine.open.value
            assertEquals(SessionStatus.Open, s0.status)
            // 模型按钮写核心给的那一项
            assertEquals("", s0.model!!.currentValue)
            assertEquals("未设置模型", s0.modelOption!!.name)
            assertFalse("还有能换的", NoModelFix.needsProvider(s0.model))

            assertTrue(engine.send("你好🙂"))
            val prompt = peer.expect("session/prompt")
            peer.answer(prompt, WalkDp1.response("B-say"))
            for (u in WalkDp1.updates("B-say")) peer.update(u.toString())
            val s = awaitOpen("failed") { !it.running && it.items.lastOrNull() is ChatItem.Footer && it.sessionUsage != null }
            val f = s.items.last() as ChatItem.Footer
            assertEquals(TurnOutcome.Failed("没有可用的模型：尚未设置默认模型，请换一个模型", "no_model"), f.outcome)
            assertTrue(NoModelFix.applies(f.outcome))
            // 「未设置模型」（空的值）不当模型名记
            assertNull(f.model)
            // size 是 0：圆环不画、不算超了窗口，累计照写
            assertEquals(0L, s.usage!!.size)
            val cell = UsageCell.of(s)
            assertNull(cell.ring)
            assertNull(cell.state)

            // 换模型：照常说
            engine.setOption(ConfigOption.MODEL, "relay/r1😀")
            val set = peer.expect("session/set_config_option")
            assertEquals("relay/r1😀", set.getJSONObject("params").getString("value"))
            peer.answer(set, WalkDp1.response("A-switch"))
            // 换的同时记成以后新会话的默认（同终端 /model）
            val def = peer.expect("_litemiyu/models/default")
            assertEquals("relay/r1😀", def.getJSONObject("params").getString("chat"))
            val after = awaitOpen("switched") { it.model?.currentValue == "relay/r1😀" }
            assertEquals("r1😀", after.modelOption!!.name)
            assertFalse(after.model!!.options.any { it.value.isEmpty() })
        }
    }

    /**
     * 删了正在看的会话用的那一家（核心连带清了默认）：回到对话页时这个会话当场重接，模型按钮马上写核心给的「未设置模型」，不等下一句话
     * （模拟器上改前：删完回来还写着被删的那个模型，发了一句才换）。
     */
    @Test
    fun removingAProviderReattachesTheIdleSessionOnReturn() = harness { h ->
        extraCaps = mapOf("cleared" to 1)
        run {
            val peer = open(Walk.result("walk", "providers_list-three"))
            engine.send("你好🙂")
            val prompt = peer.expect("session/prompt")
            peer.update("""{"sessionUpdate":"agent_message_chunk","content":{"type":"text","text":"在。"}}""")
            peer.result(prompt.get("id"), json("""{"stopReason":"end_turn"}"""))
            awaitOpen("done") { !it.running && it.items.isNotEmpty() }
            assertEquals("m1", engine.open.value.modelOption!!.name)
            engine.settings.remove("custom", forgetKey = false)
            peer.answer(peer.expect("_litemiyu/providers/remove"), json("""{"result":{"cleared":["models.chat"]}}"""))
            val listed = JSONObject(Walk.record("walk", "providers_list-dangling-default").toString())
            listed.getJSONObject("result").put("chat", JSONObject.NULL)
            peer.answer(peer.expect("_litemiyu/providers/list"), listed)
            awaitSettings("removed") { it.note is Note.Removed && it.busy == null }
            engine.backToChat()
            peer.result(peer.expect("session/close").get("id"), JSONObject())
            val resume = peer.expect("session/resume")
            peer.result(resume.get("id"), JSONObject().put("configOptions", options("load-A")))
            val s = awaitOpen("reattached") { it.model?.currentValue == "" }
            assertEquals("未设置模型", s.modelOption!!.name)
            assertTrue(s.items.isNotEmpty())
        }
    }

    @Test
    fun englishCoreNamesItNoModelSet() = harness { h ->
        newSessionOptions = options("new-en")
        run {
            open()
            assertEquals("No model set", engine.open.value.modelOption!!.name)
        }
    }

    @Test
    fun onlyTheUnsetEntryLeftMeansAddAProvider() {
        val only = ConfigOption.parse(json("""{"category":"model","currentValue":"","id":"model","name":"模型","type":"select","options":[{"name":"未设置模型","value":""}]}""")) as ConfigOption.Select
        assertTrue(NoModelFix.needsProvider(only))
        assertTrue(NoModelFix.needsProvider(null))
        assertTrue(NoModelFix.unset(only))
        val switched = ConfigOption.parse(WalkDp1.response("A-switch").getJSONObject("result").getJSONArray("configOptions").getJSONObject(0)) as ConfigOption.Select
        assertFalse(NoModelFix.unset(switched))
        val some = ConfigOption.parse(WalkDp1.response("new-B").getJSONObject("result").getJSONArray("configOptions").getJSONObject(0)) as ConfigOption.Select
        assertFalse(NoModelFix.needsProvider(some))
        assertFalse(NoModelFix.applies(TurnOutcome.Failed("HTTP 429: 慢一点😵", "rate_limited")))
        assertFalse(NoModelFix.applies(TurnOutcome.Done))
        assertFalse(NoModelFix.applies(null))
    }

    /** 「选择默认对话模型」那一步（对话页、删完进选默认的那一页）只给旧核心：新核心没有默认也开得了、读得出会话。 */
    @Test
    fun onlyAnOldCoreIsSentToPickADefault() {
        val r = Walk.result("walk", "providers_list-three")
        val providers = (0 until r.getJSONArray("providers").length()).map { Provider.parse(r.getJSONArray("providers").getJSONObject(it)) }
        val unset = ProviderList(providers, chat = null, vision = null, broken = null)
        val old = SettingsState(supported = true, providers = unset)
        assertTrue(old.hasUsableModel)
        assertTrue(old.oldCoreNeedsDefault)
        assertFalse(old.copy(coreClears = true).oldCoreNeedsDefault)
        assertFalse(old.copy(providers = unset.copy(chat = "custom/m1")).oldCoreNeedsDefault)
        assertFalse(old.copy(providers = unset.copy(providers = emptyList())).oldCoreNeedsDefault)
    }

    /** size 0 的 usage_update（没有模型时开会话、载入、发话失败以后，核心 e83b205）：不当窗口、不除零；窗口那一格是 null 时同样。 */
    @Test
    fun aZeroSizeIsUnknownNotADivisor() {
        val u = SessionUpdate.parse(JSONObject(WalkDp1.updates("B-say").first().toString())) as SessionUpdate.UsageUpdate
        assertEquals(0L, u.size)
        val cell = UsageCell.of(OpenSession(usage = Usage(u.used, u.size, u.cost), sessionUsage = u.meta?.session))
        assertNull(cell.ring)
        assertNull(cell.state)
        assertEquals("0", io.github.miyu_agent.litemiyu.ui.chat.Format.percent(2067, 0))
    }
}
