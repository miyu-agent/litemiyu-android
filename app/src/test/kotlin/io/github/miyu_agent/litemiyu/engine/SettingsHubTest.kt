package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.acp.NewProvider
import io.github.miyu_agent.litemiyu.acp.Patch
import io.github.miyu_agent.litemiyu.acp.ProviderChange
import io.github.miyu_agent.litemiyu.acp.Secret
import io.github.miyu_agent.litemiyu.acp.json
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 设置页的那一半 Engine（[SettingsHub]）：每个扩展方法成功一次、失败至少一种。假对端回的是模拟器上真核心的抄录（[Walk]）。
 */
class SettingsHubTest {
    private fun hub(h: EngineHarness) = h.engine.settings

    @Test
    fun catalogAvailableAndUnavailable() = harness { h ->
        run {
            val peer = open()
            hub(h).loadCatalog()
            val first = peer.expect("_litemiyu/providers/catalog")
            assertEquals(false, first.getJSONObject("params").getBoolean("refresh"))
            awaitSettings("loading") { it.catalog == CatalogLoad.Loading && it.busy?.op == Op.CATALOG }
            peer.answer(first, Walk.record("walk", "providers_catalog-unavailable"))
            val failed = awaitSettings("failed") { it.catalog is CatalogLoad.Failed && it.busy == null }
            assertTrue((failed.catalog as CatalogLoad.Failed).message.startsWith("未能获取模型目录"))

            hub(h).loadCatalog(refresh = true)
            val again = peer.expect("_litemiyu/providers/catalog")
            assertEquals(true, again.getJSONObject("params").getBoolean("refresh"))
            peer.answer(again, Walk.record("h5", "providers_catalog-ok"))
            val ok = awaitSettings("loaded") { it.catalog is CatalogLoad.Loaded }
            val c = (ok.catalog as CatalogLoad.Loaded).catalog
            assertEquals(listOf("OpenCode Zen", "OpenCode Go", "DeepSeek", "Anthropic", "OpenAI", "OpenRouter"), c.featured.map { it.name })
            assertEquals(listOf("FAKE_VENDOR_KEY"), c.all.single { it.id == "fakevendor" }.env)
            assertFalse(c.featured.first().supported)
        }
    }

    @Test
    fun addCustomAndTheTwoKindsOfResult() = harness { h ->
        run {
            val peer = open()
            hub(h).add(NewProvider.Custom(baseUrl = "http://127.0.0.1:18961/v1", name = "本机假模型", driver = "openai-chat", key = Secret(KEY)))
            val add = peer.expect("_litemiyu/providers/add")
            assertEquals(KEY, add.getJSONObject("params").getJSONObject("custom").getString("key"))
            awaitSettings("busy") { it.busy == Busy(Op.ADD, null) }
            peer.answer(add, Walk.record("walk", "providers_add-ok"))
            peer.answer(peer.expect("_litemiyu/providers/list"), Walk.record("walk", "providers_list-three"))
            val s = awaitSettings("added") { it.note is Note.Added && it.busy == null }
            val p = (s.note as Note.Added).provider
            assertEquals("custom", p.id)
            assertNull(p.modelsError)
            assertEquals(3, s.providers!!.providers.size)
            assertTrue(s.hasUsableModel)

            hub(h).add(NewProvider.Custom(baseUrl = "http://127.0.0.1:1/v1", key = Secret(KEY)))
            peer.answer(peer.expect("_litemiyu/providers/add"), Walk.record("walk", "providers_add-models-error"))
            peer.answer(peer.expect("_litemiyu/providers/list"), Walk.record("walk", "providers_list-three"))
            val e = awaitSettings("models error") { (it.note as? Note.Added)?.provider?.id == "custom-2" }
            assertEquals("无法连接（连接被拒绝）", (e.note as Note.Added).provider.modelsError)
            assertNoKey(h)
        }
    }

    @Test
    fun addRefusedByTheCoreShowsItsMessage() = harness { h ->
        run {
            val peer = open()
            hub(h).add(NewProvider.FromCatalog("deepseek", Secret(KEY)))
            peer.answer(peer.expect("_litemiyu/providers/add"), Walk.record("walk", "providers_add-need-key"))
            val s = awaitSettings("refused") { it.note is Note.Failed && it.busy == null }
            assertEquals(Note.Failed(Op.ADD, null, "配置里、目录里都没有这个供应商"), s.note)
            hub(h).add(NewProvider.Custom(baseUrl = "not a url", key = Secret(KEY)))
            peer.answer(peer.expect("_litemiyu/providers/add"), Walk.record("walk", "providers_add-bad-url"))
            // 出错的话先写、「忙」在这一件做完以后才清（SettingsHub.run）：等两样都到了再看（原来只等话，偶尔看到还忙着，三遍错一遍）
            val bad = awaitSettings("bad url") { (it.note as? Note.Failed)?.message?.startsWith("地址无效") == true && it.busy == null }
            assertTrue(bad.busy == null)
            assertNoKey(h)
        }
    }

    // 第二轮（B-7）起测试通过以后不替人设默认的对话模型（docs/02 第七节第 5 条），由人在列表里选：
    // 以前这里断言紧接着发 models/default，现在断言不发，人选了以后才发。
    @Test
    fun onboardingConnectAddsAndTestsThenThePersonPicksTheDefault() = harness { h ->
        run {
            val peer = open()
            val s0 = engine.settings.state.value
            assertTrue(engine.offerOnboarding(s0))
            assertFalse("offered only once", engine.offerOnboarding(s0))
            hub(h).add(NewProvider.Custom(baseUrl = "http://127.0.0.1:18961/v1", key = Secret(KEY)), connect = true)
            peer.answer(peer.expect("_litemiyu/providers/add"), Walk.record("walk", "providers_add-ok"))
            peer.answer(peer.expect("_litemiyu/providers/list"), Walk.record("walk", "providers_list-three"))
            val test = peer.expect("_litemiyu/providers/test")
            assertEquals("custom", test.getJSONObject("params").getString("id"))
            awaitSettings("testing") { it.busy == Busy(Op.TEST, "custom") }
            peer.answer(test, Walk.record("walk", "providers_test-ok"))
            peer.answer(peer.expect("_litemiyu/providers/list"), Walk.record("walk", "providers_list-three"))
            val s = awaitSettings("connected") { it.note is Note.Connected && it.busy == null }
            val n = s.note as Note.Connected
            assertEquals("custom", n.provider.id)
            assertEquals(listOf("m1", "m2"), n.provider.models.map { it.id })
            // 核心 3f729aa 成功时 model 也给 null：不预选。
            assertNull(n.tested)
            assertEquals("本机假模型 连接成功，已获取 2 个模型", n.detail)
            peer.expectNothing()
            // 人选了 m2。
            val before = s.opsDone
            hub(h).setDefaults(chat = Patch.Set("custom/m2"))
            val def = peer.expect("_litemiyu/models/default")
            assertEquals("custom/m2", def.getJSONObject("params").getString("chat"))
            assertFalse(def.getJSONObject("params").has("vision"))
            peer.result(def.get("id"), json("""{"chat":"custom/m2","vision":null}"""))
            peer.answer(peer.expect("_litemiyu/providers/list"), Walk.record("walk", "providers_list-three"))
            awaitSettings("set") { it.opsDone > before && it.busy == null }
        }
    }

    @Test
    fun onboardingConnectStopsWhenTheTestFails() = harness { h ->
        run {
            val peer = open()
            hub(h).add(NewProvider.Custom(baseUrl = "http://127.0.0.1:1/v1", key = Secret(KEY)), connect = true)
            peer.answer(peer.expect("_litemiyu/providers/add"), Walk.record("walk", "providers_add-models-error"))
            peer.answer(peer.expect("_litemiyu/providers/list"), Walk.record("walk", "providers_list-three"))
            peer.answer(peer.expect("_litemiyu/providers/test"), Walk.record("walk", "providers_test-fail"))
            val s = awaitSettings("tested") { it.note is Note.Tested && it.busy == null }
            assertFalse((s.note as Note.Tested).result.ok)
            peer.expectNothing()
        }
    }

    @Test
    fun onboardingRetryWithANewKeyThenConnects() = harness { h ->
        run {
            val peer = open(Walk.result("walk", "providers_list-three"))
            hub(h).connect("custom-2", Secret(KEY))
            val u = peer.expect("_litemiyu/providers/update")
            assertEquals(KEY, u.getJSONObject("params").getString("key"))
            awaitSettings("updating") { it.busy == Busy(Op.UPDATE, "custom-2") }
            peer.answer(u, Walk.record("walk", "providers_update-key"))
            peer.answer(peer.expect("_litemiyu/providers/list"), Walk.record("walk", "providers_list-three"))
            val test = peer.expect("_litemiyu/providers/test")
            assertEquals("custom-2", test.getJSONObject("params").getString("id"))
            peer.answer(test, Walk.record("walk", "providers_test-ok"))
            peer.answer(peer.expect("_litemiyu/providers/list"), Walk.record("walk", "providers_list-three"))
            val s = awaitSettings("connected") { it.note is Note.Connected && it.busy == null }
            // 列表里这一家还没有模型：用 update 回来的那一份（有 m1）；默认模型不替人设（不发 models/default）。
            val n = s.note as Note.Connected
            assertEquals("custom-2", n.provider.id)
            assertTrue(n.provider.models.any { it.selectable })

            // 不换密钥再试：不发 update，直接测试；没过还是 Tested。
            hub(h).connect("custom-2", null)
            peer.answer(peer.expect("_litemiyu/providers/test"), Walk.record("walk", "providers_test-fail"))
            awaitSettings("still failing") { (it.note as? Note.Tested)?.result?.ok == false && it.busy == null }
            peer.expectNothing()
            assertNoKey(h)
        }
    }

    @Test
    fun updateTestRefreshAndRemove() = harness { h ->
        run {
            val peer = open(Walk.result("walk", "providers_list-three"))
            hub(h).update(ProviderChange("custom-2", baseUrl = Patch.Set("http://127.0.0.1:18961/v1"), key = Patch.Set(Secret(KEY))))
            val u = peer.expect("_litemiyu/providers/update")
            assertEquals(KEY, u.getJSONObject("params").getString("key"))
            assertFalse(u.getJSONObject("params").has("name"))
            peer.answer(u, Walk.record("walk", "providers_update-key"))
            peer.answer(peer.expect("_litemiyu/providers/list"), Walk.record("walk", "providers_list-three"))
            awaitSettings("updated") { it.note is Note.Updated && it.busy == null }

            hub(h).update(ProviderChange("nope", key = Patch.Set(Secret(KEY))))
            peer.answer(peer.expect("_litemiyu/providers/update"), Walk.record("walk", "providers_update-unknown"))
            // 核心说是哪一格（`data.field`）：编辑一家的页面照它把话写在那一格下面，不是窗里的格子的写在「保存」下面。
            // 下一件紧接着就调：等「忙」也清了（出错的话先写，「忙」在这一件做完以后才清，SettingsHub.run；只等话的话，偶尔下一件调的时候
            // 这一件还算在跑，下一件照「跑着的时候再调的不接」被扔掉，对端 5 秒没收到。m63 红在删的那一下就是这样，见 h143 笔记）
            awaitSettings("unknown") { it.note == Note.Failed(Op.UPDATE, "nope", "配置里、目录里都没有这个供应商", field = "id") && it.busy == null }

            hub(h).test("custom")
            peer.answer(peer.expect("_litemiyu/providers/test"), Walk.record("walk", "providers_test-ok"))
            peer.answer(peer.expect("_litemiyu/providers/list"), Walk.record("walk", "providers_list-three"))
            val ok = awaitSettings("tested") { it.note is Note.Tested && it.busy == null }
            assertTrue((ok.note as Note.Tested).result.ok)
            hub(h).test("custom-2")
            peer.answer(peer.expect("_litemiyu/providers/test"), Walk.record("walk", "providers_test-fail"))
            peer.answer(peer.expect("_litemiyu/providers/list"), Walk.record("walk", "providers_list-three"))
            val bad = awaitSettings("test failed") { (it.note as? Note.Tested)?.result?.ok == false && it.busy == null }
            assertEquals("关着的端口 连接失败：无法连接（连接被拒绝）", (bad.note as Note.Tested).result.detail)

            hub(h).refreshModels("custom")
            peer.answer(peer.expect("_litemiyu/providers/refresh"), Walk.record("walk", "providers_refresh-ok"))
            peer.answer(peer.expect("_litemiyu/providers/list"), Walk.record("walk", "providers_list-three"))
            awaitSettings("refreshed") { it.note is Note.Refreshed && it.busy == null }
            hub(h).refreshModels("custom-2")
            peer.answer(peer.expect("_litemiyu/providers/refresh"), Walk.record("walk", "providers_refresh-fail"))
            awaitSettings("refresh failed") { it.note == Note.Failed(Op.REFRESH, "custom-2", "无法连接（连接被拒绝）") && it.busy == null }

            hub(h).remove("custom", forgetKey = true)
            val r = peer.expect("_litemiyu/providers/remove")
            assertEquals(true, r.getJSONObject("params").getBoolean("forgetKey"))
            peer.answer(r, Walk.record("walk", "providers_remove"))
            peer.answer(peer.expect("_litemiyu/providers/list"), Walk.record("walk", "providers_list-dangling-default"))
            // 默认的对话模型还指着删掉的那一家（旧核心 db049de 不替你改，握手里没有 cleared）：应用连带清掉，只清对话模型（看图模型没设）
            val clear = peer.expect("_litemiyu/models/default")
            assertTrue(clear.getJSONObject("params").isNull("chat"))
            assertFalse(clear.getJSONObject("params").has("vision"))
            peer.answer(clear, Walk.record("walk", "models_default-read"))
            peer.answer(peer.expect("_litemiyu/providers/list"), cleared())
            // 清掉了什么同核心的 cleared 一样记下（设置页照它写「已删除，并已清空 默认对话模型」）
            val removed = awaitSettings("removed") { it.note == Note.Removed("custom", listOf(Cleared.CHAT)) && it.busy == null }
            assertNull(removed.providers!!.chat)
            assertTrue(removed.providers.providers.none { it.id == "custom" })
            assertNoKey(h)
        }
    }

    /** 删完重读的列表：默认的对话模型已经清掉（核心自己清了，或者应用清过）。 */
    private fun cleared(chat: String? = null, vision: String? = null): JSONObject =
        JSONObject(Walk.record("walk", "providers_list-dangling-default").toString()).also {
            it.getJSONObject("result").put("chat", chat ?: JSONObject.NULL).put("vision", vision ?: JSONObject.NULL)
        }

    @Test
    fun whenTheCoreAlreadyClearedTheDefaultsNothingMoreIsSent() = harness { h ->
        run {
            val peer = open(Walk.result("walk", "providers_list-three"))
            hub(h).remove("custom", forgetKey = false)
            peer.answer(peer.expect("_litemiyu/providers/remove"), Walk.record("walk", "providers_remove"))
            // 核心以后自己清了：删完的列表里两个默认都是 null
            peer.answer(peer.expect("_litemiyu/providers/list"), cleared())
            awaitSettings("removed") { it.note == Note.Removed("custom") && it.busy == null }
            // 下一条就是这里自己要的列表，中间没有 models/default（有的话 expect 会报「expected …, got models/default」）
            hub(h).loadProviders()
            peer.answer(peer.expect("_litemiyu/providers/list"), cleared())
            awaitSettings("listed") { it.providers?.chat == null }
        }
    }

    @Test
    fun aDefaultOnAnotherProviderIsLeftAloneAndTheVisionOneIsClearedToo() = harness { h ->
        run {
            val peer = open(Walk.result("walk", "providers_list-three"))
            hub(h).remove("custom", forgetKey = false)
            peer.answer(peer.expect("_litemiyu/providers/remove"), Walk.record("walk", "providers_remove"))
            // 对话模型在别的一家（模型名里带 /），看图模型在删掉的那一家
            peer.answer(peer.expect("_litemiyu/providers/list"), cleared(chat = "custom-3/opencode-go/deepseek-v4.1-flash", vision = "custom/看图🐱"))
            val clear = peer.expect("_litemiyu/models/default")
            assertFalse(clear.getJSONObject("params").has("chat"))
            assertTrue(clear.getJSONObject("params").isNull("vision"))
            peer.answer(clear, Walk.record("walk", "models_default-read"))
            peer.answer(peer.expect("_litemiyu/providers/list"), cleared(chat = "custom-3/opencode-go/deepseek-v4.1-flash"))
            val s = awaitSettings("removed") { it.note == Note.Removed("custom", listOf(Cleared.VISION)) && it.busy == null }
            assertEquals("custom-3/opencode-go/deepseek-v4.1-flash", s.providers!!.chat)
            assertNull(s.providers.vision)
        }
    }

    @Test
    fun clearingFailsQuietlyAndTheRemovalStillCounts() = harness { h ->
        run {
            val peer = open(Walk.result("walk", "providers_list-three"))
            hub(h).remove("custom", forgetKey = false)
            peer.answer(peer.expect("_litemiyu/providers/remove"), Walk.record("walk", "providers_remove"))
            peer.answer(peer.expect("_litemiyu/providers/list"), Walk.record("walk", "providers_list-dangling-default"))
            // 清不成（核心拒了）：删照样算成了，设置页照旧看得出它指着一家不存在的供应商
            peer.answer(peer.expect("_litemiyu/models/default"), Walk.record("walk", "models_default-vision"))
            val s = awaitSettings("removed") { it.note == Note.Removed("custom") && it.busy == null }
            assertEquals("custom/m1", s.providers!!.chat)
        }
    }

    /**
     * 握手里有 cleared 的核心（e83b205 起）删的时候自己连带清（docs/01 第三十三节）：应用照它回的 `cleared` 记下清了什么，不再调 `models/default`，
     * 删完重读的列表里就算还指着别处也不动。
     */
    @Test
    fun aCoreThatClearsIsTakenAtItsWordAndNothingMoreIsSent() = harness { h ->
        extraCaps = mapOf("cleared" to 1)
        run {
            val peer = open(Walk.result("walk", "providers_list-three"))
            assertTrue(engine.settings.state.value.coreClears)
            hub(h).remove("custom", forgetKey = true)
            peer.answer(peer.expect("_litemiyu/providers/remove"), json("""{"result":{"cleared":["models.chat","models.vision","models.flagship"]}}"""))
            // 重读的列表里默认还指着删掉的那一家（造的：新核心不会这样）：照旧什么都不发，核心说了算
            peer.answer(peer.expect("_litemiyu/providers/list"), Walk.record("walk", "providers_list-dangling-default"))
            awaitSettings("removed") {
                it.note == Note.Removed("custom", listOf(Cleared.CHAT, Cleared.VISION, Cleared.FLAGSHIP)) && it.busy == null
            }
            // 下一条就是这里自己要的列表，中间没有 models/default
            hub(h).loadProviders()
            peer.answer(peer.expect("_litemiyu/providers/list"), cleared())
            awaitSettings("listed") { it.providers?.chat == null }
            // 什么都没清的：{}
            hub(h).remove("custom-2", forgetKey = false)
            peer.answer(peer.expect("_litemiyu/providers/remove"), Walk.record("walk", "providers_remove"))
            peer.answer(peer.expect("_litemiyu/providers/list"), cleared())
            awaitSettings("removed nothing") { it.note == Note.Removed("custom-2") && it.busy == null }
            peer.expectNothing()
        }
    }

    @Test
    fun removeRefusedWhenTheConfigIsBroken() = harness { h ->
        run {
            val peer = open(Walk.result("broken", "providers_list"))
            assertEquals("config.toml has a syntax error at line 3, column 13: fix it by hand, then reopen", engine.settings.state.value.broken)
            assertFalse("a broken config never offers onboarding", engine.offerOnboarding(engine.settings.state.value))
            hub(h).remove("custom", forgetKey = false)
            peer.answer(peer.expect("_litemiyu/providers/remove"), Walk.record("broken", "providers_add"))
            awaitSettings("refused") { (it.note as? Note.Failed)?.op == Op.REMOVE && it.busy == null }
        }
    }

    @Test
    fun defaultModels() = harness { h ->
        run {
            val peer = open(Walk.result("walk", "providers_list-three"))
            hub(h).setDefaults(chat = Patch.Set("custom/m1"))
            val d = peer.expect("_litemiyu/models/default")
            assertEquals("custom/m1", d.getJSONObject("params").getString("chat"))
            peer.answer(d, Walk.record("walk", "models_default-chat"))
            peer.answer(peer.expect("_litemiyu/providers/list"), Walk.record("walk", "providers_list-three"))
            awaitSettings("set") { it.busy == null && it.note == null }

            hub(h).setDefaults(vision = Patch.Set("custom/m2"))
            peer.answer(peer.expect("_litemiyu/models/default"), Walk.record("walk", "models_default-vision"))
            // 下一件紧接着就调：等「忙」也清了（同 updateTestRefreshAndRemove）
            awaitSettings("refused") { it.note == Note.Failed(Op.DEFAULTS, null, "「custom/m2」的值无效") && it.busy == null }

            hub(h).setDefaults(vision = Patch.Clear)
            val clear = peer.expect("_litemiyu/models/default")
            assertTrue(clear.getJSONObject("params").isNull("vision"))
            assertFalse(clear.getJSONObject("params").has("chat"))
        }
    }

    @Test
    fun settingsListSetRejectAndReset() = harness { h ->
        run {
            val peer = open()
            hub(h).loadItems()
            peer.answer(peer.expect("_litemiyu/settings/list"), Walk.record("walk", "settings_list"))
            val s = awaitSettings("items") { it.items != null }
            assertEquals(8, s.items!!.size)
            assertEquals(listOf("compaction", "sessions", "display", "new_session", "profile"), s.items.map { it.group }.distinct())

            hub(h).set("compaction.line", 200L)
            val bad = peer.expect("_litemiyu/settings/set")
            assertEquals(200, bad.getJSONObject("params").getInt("value"))
            peer.answer(bad, Walk.record("walk", "settings_set-bad-value"))
            val rejected = awaitSettings("rejected") { it.rejected.isNotEmpty() && it.busy == null }
            assertEquals(mapOf("compaction.line" to "「压缩触发线」的值无效"), rejected.rejected)
            assertNull(rejected.note)

            hub(h).set("compaction.line", 80L)
            peer.answer(peer.expect("_litemiyu/settings/set"), Walk.record("walk", "settings_set-int"))
            val set = awaitSettings("set") { it.rejected.isEmpty() && it.busy == null }
            val item = set.items!!.single { it.key == "compaction.line" }
            assertEquals(80L, item.value)
            assertFalse(item.isDefault)

            hub(h).set("compaction.line", null)
            val reset = peer.expect("_litemiyu/settings/set")
            assertTrue(reset.getJSONObject("params").isNull("value"))
            peer.answer(reset, Walk.record("walk", "settings_set-reset"))
            awaitSettings("reset") { s2 -> s2.busy == null && s2.items!!.single { it.key == "compaction.line" }.isDefault }
        }
    }

    @Test
    fun settingsListOfABrokenConfig() = harness { h ->
        run {
            val peer = open()
            hub(h).loadItems()
            peer.answer(peer.expect("_litemiyu/settings/list"), Walk.record("broken", "settings_list"))
            val s = awaitSettings("broken") { it.items != null }
            assertTrue(s.items!!.isEmpty())
            assertTrue(s.broken!!.startsWith("config.toml has a syntax error"))
            hub(h).set("compaction.line", 80L)
            peer.answer(peer.expect("_litemiyu/settings/set"), Walk.record("broken", "settings_set"))
            awaitSettings("refused") { it.rejected["compaction.line"]?.startsWith("config.toml") == true }
        }
    }

    @Test
    fun promptGetSaveResetAndFailure() = harness { h ->
        run {
            val peer = open()
            hub(h).loadPrompt()
            peer.answer(peer.expect("_litemiyu/prompt/get"), Walk.record("walk", "prompt_get"))
            awaitSettings("builtin") { it.prompt?.builtin == true }
            hub(h).savePrompt("回答要短。🐱")
            val save = peer.expect("_litemiyu/prompt/set")
            assertEquals("回答要短。🐱", save.getJSONObject("params").getString("text"))
            peer.answer(save, Walk.record("walk", "prompt_set-text"))
            awaitSettings("saved") { it.prompt?.builtin == false && it.busy == null && it.note == Note.PromptSaved(reset = false) }
            hub(h).resetPrompt()
            val reset = peer.expect("_litemiyu/prompt/set")
            assertTrue(reset.getJSONObject("params").getBoolean("reset"))
            peer.answer(reset, Walk.record("walk", "prompt_set-reset"))
            awaitSettings("reset") { it.prompt?.builtin == true && it.busy == null && it.note == Note.PromptSaved(reset = true) }
            // 写不进（磁盘满、权限不对）：约定里是 -32603、reason internal。没有抄录，照约定造一个。
            hub(h).savePrompt("x")
            val fail = peer.expect("_litemiyu/prompt/set")
            peer.error(fail.get("id"), -32603, "无法保存提示词：只读文件系统", JSONObject().put("field", "text").put("reason", "internal"))
            awaitSettings("failed") { it.note == Note.Failed(Op.PROMPT, null, "无法保存提示词：只读文件系统") }
        }
    }

    @Test
    fun cancellingANetworkCallSendsCancelRequestAndReloads() = harness { h ->
        run {
            val peer = open()
            hub(h).add(NewProvider.Custom(baseUrl = "http://10.0.0.1/v1", key = Secret(KEY)))
            val add = peer.expect("_litemiyu/providers/add")
            awaitSettings("busy") { it.busy?.op == Op.ADD }
            hub(h).cancel()
            val cancel = peer.expect("\$/cancel_request")
            assertEquals(add.getLong("id"), cancel.getJSONObject("params").getLong("requestId"))
            // 已经写进配置的不撤回：重读一次列表。
            peer.answer(peer.expect("_litemiyu/providers/list"), Walk.record("walk", "providers_list-three"))
            val s = awaitSettings("cancelled") { it.busy == null && it.note is Note.Failed }
            assertTrue((s.note as Note.Failed).cancelled)
            // 核心晚到的 -32800 对不上编号，丢掉。
            peer.error(add.get("id"), -32800, "cancelled")
            assertEquals(3, s.providers!!.providers.size)

            hub(h).loadCatalog()
            peer.expect("_litemiyu/providers/catalog")
            hub(h).cancel()
            peer.expect("\$/cancel_request")
            awaitSettings("catalog idle") { it.catalog == CatalogLoad.Idle && it.busy == null }
        }
    }

    @Test
    fun oneOperationAtATime() = harness { h ->
        run {
            val peer = open()
            hub(h).test("custom")
            val t = peer.expect("_litemiyu/providers/test")
            awaitSettings("busy") { it.busy?.op == Op.TEST }
            hub(h).remove("custom", forgetKey = true)
            peer.expectNothing()
            peer.answer(t, Walk.record("walk", "providers_test-ok"))
            peer.answer(peer.expect("_litemiyu/providers/list"), Walk.record("walk", "providers_list-three"))
            awaitSettings("done") { it.busy == null }
        }
    }

    @Test
    fun aCoreWithoutTheExtensionIsSaidSoAndNothingIsSent() = harness(null) { h ->
        run {
            val peer = open()
            assertEquals(false, engine.settings.state.value.supported)
            assertEquals(CoreStatus.Ready("litemiyu", "2026.11.2", null), engine.core.value)
            hub(h).loadProviders()
            hub(h).loadCatalog()
            hub(h).set("compaction.line", 80L)
            peer.expectNothing()
            assertFalse(engine.offerOnboarding(engine.settings.state.value))
        }
    }

    /** 密钥不在状态的 toString、日志、出错的话里。 */
    private fun assertNoKey(h: EngineHarness) {
        val s = h.engine.settings.state.value
        assertFalse("state: $s", s.toString().contains(KEY))
        synchronized(h.logs) { h.logs.forEach { assertFalse("log: $it", it.contains(KEY)) } }
        assertFalse(NewProvider.FromCatalog("x", Secret(KEY)).toString().contains(KEY))
        assertFalse(ProviderChange("x", key = Patch.Set(Secret(KEY))).toString().contains(KEY))
    }

    companion object {
        /** 编的假密钥。 */
        const val KEY = "sk-h10-made-up-placeholder-7777"
    }
}
