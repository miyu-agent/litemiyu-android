package io.github.miyu_agent.litemiyu.acp

import io.github.miyu_agent.litemiyu.acp.AcpHarness.Companion.acpTest
import kotlinx.coroutines.async
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 设置扩展方法：照 docs/01-设置扩展方法.md 的形状（和帮手五在核心一侧的测试里看到的格子）写剧本。 */
class SettingsApiTest {
    private val h = AcpHarness()
    private val api get() = h.client.settings

    @After
    fun tearDown() = h.close()

    /** 对端收下一个请求、核对方法名，回 [result]，交回请求的参数。 */
    private fun answer(method: String, result: String): JSONObject {
        val m = h.expect(method)
        h.peer.result(m.getLong("id"), json(result))
        return m.getJSONObject("params")
    }

    private fun refuse(method: String, code: Int, message: String, data: String): JSONObject {
        val m = h.expect(method)
        h.peer.error(m.getLong("id"), code, message, json(data))
        return m.getJSONObject("params")
    }

    @Test
    fun catalogReadsBothListsAndTheUnavailableCase() = acpTest {
        val got = async { api.catalog() }
        val p = answer(
            "_litemiyu/providers/catalog",
            """{"available":true,"featured":[{"id":"deepseek","name":"DeepSeek 深度求索🐳","supported":true,"env":["DEEPSEEK_API_KEY"]}],
            "all":[{"id":"deepseek","name":"DeepSeek","supported":true,"env":["DEEPSEEK_API_KEY"]},{"id":"old","name":"旧的","supported":false,"env":[]}]}""",
        )
        assertFalse(p.getBoolean("refresh"))
        val c = got.await()
        assertTrue(c.available)
        assertEquals(Vendor("deepseek", "DeepSeek 深度求索🐳", true, listOf("DEEPSEEK_API_KEY")), c.featured.single())
        assertFalse(c.all[1].supported)
        val down = async { api.catalog(refresh = true) }
        assertTrue(answer("_litemiyu/providers/catalog", """{"available":false,"featured":[],"all":[],"error":"取不到目录：网络不通📡"}""").getBoolean("refresh"))
        assertEquals("取不到目录：网络不通📡", down.await().error)
    }

    @Test
    fun providersListReadsEveryField() = acpTest {
        val got = async { api.providers() }
        answer("_litemiyu/providers/list", """{"providers":[$PROVIDER,
            {"id":"mine","name":"我的中转站🚀","catalog":null,"driver":null,"baseUrl":null,"key":"missing","usable":false,
             "reason":"推不出地址","models":[{"id":"m2","name":"m2","selectable":false,"images":false,"efforts":[],"custom":true}],"modelsFetchedAt":null}],
            "chat":"deepseek/deepseek-chat","vision":null,"broken":null}""")
        val list = got.await()
        assertEquals("deepseek/deepseek-chat", list.chat)
        assertNull(list.vision)
        assertNull(list.broken)
        val d = list.providers[0]
        assertEquals("openai-chat", d.driver)
        assertEquals(KeyState.SECRET, d.key)
        assertTrue(d.usable)
        assertEquals(listOf("low", "high"), d.models[0].efforts)
        assertTrue(d.models[0].images)
        assertEquals("2026-12-03T02:00:00Z", d.modelsFetchedAt)
        val mine = list.providers[1]
        assertEquals("我的中转站🚀", mine.name)
        assertEquals(KeyState.MISSING, mine.key)
        assertFalse(mine.usable)
        assertNull(mine.baseUrl)
        assertTrue(mine.models.single().custom)
    }

    @Test
    fun addFromCatalogSendsTheKeyOnlyOnTheWireAndReadsModelsError() = acpTest {
        val key = Secret("placeholder-key-🙂")
        val change = NewProvider.FromCatalog("deepseek", key)
        assertFalse(change.toString().contains("placeholder-key"))
        assertFalse(key.toString().contains("placeholder-key"))
        val got = async { api.add(change) }
        val p = answer("_litemiyu/providers/add", PROVIDER.replace("\"modelsFetchedAt\"", "\"modelsError\":\"超时了⏰\",\"modelsFetchedAt\""))
        assertEquals("deepseek", p.getString("catalog"))
        assertEquals("placeholder-key-🙂", p.getString("key"))
        assertEquals("超时了⏰", got.await().modelsError)
        assertTrue(h.logs.none { "placeholder-key" in it })
    }

    @Test
    fun addCustomWritesTheNestedObject() = acpTest {
        val got = async { api.add(NewProvider.Custom(baseUrl = "https://中转.example/v1", name = "中转🚀", keyEnv = "MY_KEY")) }
        val p = answer("_litemiyu/providers/add", PROVIDER)
        val c = p.getJSONObject("custom")
        assertEquals("https://中转.example/v1", c.getString("baseUrl"))
        assertEquals("MY_KEY", c.getString("keyEnv"))
        assertFalse(c.has("id"))
        assertFalse(c.has("key"))
        assertFalse(p.has("catalog"))
        got.await()
    }

    @Test
    fun updateSendsOnlyWhatChangedAndNullForCleared() = acpTest {
        val got = async {
            api.update(ProviderChange("deepseek", name = Patch.Set("深度求索✅"), baseUrl = Patch.Clear, key = Patch.Set(Secret("placeholder-new"))))
        }
        val p = answer("_litemiyu/providers/update", PROVIDER)
        assertEquals("深度求索✅", p.getString("name"))
        assertTrue(p.has("baseUrl") && p.isNull("baseUrl"))
        assertFalse(p.has("driver"))
        assertEquals("placeholder-new", p.getString("key"))
        assertEquals("deepseek", got.await().id)
    }

    @Test
    fun removeRefreshTestAndDefaults() = acpTest {
        val removed = async { api.remove("deepseek", forgetKey = true) }
        assertTrue(answer("_litemiyu/providers/remove", "{}").getBoolean("forgetKey"))
        removed.await()
        val refreshed = async { api.refresh("deepseek") }
        assertEquals("deepseek", answer("_litemiyu/providers/refresh", PROVIDER).getString("id"))
        refreshed.await()
        val tested = async { api.test("deepseek") }
        assertTrue(answer("_litemiyu/providers/test", """{"ok":true,"model":"deepseek-chat","detail":"连上了，回了一句话✅"}""").isNull("model"))
        assertEquals(ConnectionTest(true, "deepseek-chat", "连上了，回了一句话✅"), tested.await())
        val read = async { api.defaultModels() }
        assertEquals(0, answer("_litemiyu/models/default", """{"chat":"deepseek/deepseek-chat","vision":null}""").length())
        assertEquals(DefaultModels("deepseek/deepseek-chat", null), read.await())
        val set = async { api.defaultModels(chat = Patch.Set("mine/m2"), vision = Patch.Clear) }
        val p = answer("_litemiyu/models/default", """{"chat":"mine/m2","vision":null}""")
        assertEquals("mine/m2", p.getString("chat"))
        assertTrue(p.isNull("vision"))
        assertEquals("mine/m2", set.await().chat)
    }

    @Test
    fun settingsListAndSetCoverEveryKind() = acpTest {
        val got = async { api.list() }
        answer("_litemiyu/settings/list", """{"items":[
            {"key":"compaction.line","group":"compaction","groupLabel":"压缩","label":"压缩触发线","help":"上下文用到窗口的百分之几时自动压缩。","kind":"int","min":20,"max":95,"value":85,"default":85,"isDefault":true},
            {"key":"ui.language","group":"ui","label":"界面语言","kind":"choice","choices":[{"value":"zh","label":"中文"},{"value":"en","label":"English"}],"value":"zh","default":"en","isDefault":false},
            {"key":"jobs.max_running","label":"后台任务最长","kind":"duration","min":60,"max":7200,"value":"30m","default":"30m","isDefault":true},
            {"key":"compaction.prepare","label":"提前准备","kind":"bool","value":true,"default":true,"isDefault":true},
            {"key":"profile.name","label":"称呼","kind":"text","maxLength":64,"value":null,"default":null,"isDefault":true},
            {"key":"profile.about","label":"关于你","kind":"multiline","maxLength":2000,"value":"喜欢简短的回答🙂","isDefault":false},
            {"label":"no key"}],"broken":null}""")
        val items = got.await().items
        assertEquals(6, items.size)
        val line = items[0]
        assertEquals(SettingKind.INT, line.kind)
        assertEquals(20L, line.min)
        assertEquals(85L, line.value)
        assertEquals("压缩", line.groupLabel)
        assertEquals(listOf(SettingChoice("zh", "中文"), SettingChoice("en", "English")), items[1].choices)
        assertEquals("30m", items[2].value)
        assertEquals(true, items[3].value)
        assertEquals(64, items[4].maxLength)
        assertNull(items[4].value)
        assertEquals("喜欢简短的回答🙂", items[5].value)

        val set = async { api.set("compaction.line", 80) }
        val p = answer("_litemiyu/settings/set", """{"key":"compaction.line","kind":"int","value":80,"default":85,"isDefault":false}""")
        assertEquals(80, p.getInt("value"))
        assertEquals(80L, set.await().value)
        val reset = async { api.set("compaction.line", null) }
        assertTrue(answer("_litemiyu/settings/set", """{"key":"compaction.line","kind":"int","value":85,"isDefault":true}""").isNull("value"))
        assertTrue(reset.await().isDefault)
    }

    @Test
    fun promptGetSetReset() = acpTest {
        val got = async { api.prompt() }
        answer("_litemiyu/prompt/get", """{"text":"你是一个助手。🙂","builtin":true}""")
        assertEquals(PromptText("你是一个助手。🙂", true), got.await())
        val set = async { api.setPrompt("我自己的提示词✅") }
        assertEquals("我自己的提示词✅", answer("_litemiyu/prompt/set", """{"text":"我自己的提示词✅","builtin":false}""").getString("text"))
        assertFalse(set.await().builtin)
        val reset = async { api.resetPrompt() }
        assertTrue(answer("_litemiyu/prompt/set", """{"text":"你是一个助手。🙂","builtin":true}""").getBoolean("reset"))
        assertTrue(reset.await().builtin)
    }

    @Test
    fun errorReasonsBecomeAnEnumAndUnknownCodesKeepTheirText() = acpTest {
        suspend fun failure(method: String, code: Int, data: String, call: suspend () -> Unit): RpcException {
            val r = async { runCatching { call() } }
            refuse(method, code, "给人看的话🙂", data)
            return r.await().exceptionOrNull() as RpcException
        }
        val bad = failure("_litemiyu/providers/add", -32602, """{"field":"baseUrl","reason":"bad_url"}""") {
            api.add(NewProvider.Custom(baseUrl = "不是地址"))
        } as SettingsException
        assertEquals(SettingsReason.BAD_URL, bad.reason)
        assertEquals("baseUrl", bad.field)
        assertEquals("给人看的话🙂", bad.message)
        for (r in SettingsReason.entries.filter { it != SettingsReason.OTHER }) {
            val e = failure("_litemiyu/settings/set", -32602, """{"field":"key","reason":"${r.wire}"}""") { api.set("x", 1) }
            assertEquals(r, (e as SettingsException).reason)
        }
        val http = failure("_litemiyu/providers/test", -32000, """{"reason":"http","status":429}""") { api.test("deepseek") }
        assertEquals(SettingsReason.HTTP, (http as SettingsException).reason)
        assertEquals(429, http.status)
        val future = failure("_litemiyu/settings/set", -32602, """{"field":"value","reason":"too_spicy"}""") { api.set("x", "y") }
        assertEquals(SettingsReason.OTHER, (future as SettingsException).reason)
        assertEquals("too_spicy", future.reasonCode)
        val plain = failure("_litemiyu/settings/list", -32601, """{"other":1}""") { api.list() }
        assertFalse(plain is SettingsException)
        assertEquals(-32601, plain.code)
    }

    @Test
    fun cancellingANetworkCallSendsCancelRequest() = acpTest {
        val job = async { api.refresh("deepseek") }
        val id = h.expect("_litemiyu/providers/refresh").getLong("id")
        job.cancel()
        val cancel = h.expect("\$/cancel_request")
        assertEquals(id, cancel.getJSONObject("params").getLong("requestId"))
    }

    companion object {
        const val PROVIDER = """{"id":"deepseek","name":"DeepSeek","catalog":"deepseek","driver":"openai-chat","baseUrl":"https://api.deepseek.com",
            "key":"secret","usable":true,"reason":null,
            "models":[{"id":"deepseek-chat","name":"deepseek-chat","selectable":true,"images":true,"efforts":["low","high"],"custom":false}],
            "modelsFetchedAt":"2026-12-03T02:00:00Z"}"""
    }
}
