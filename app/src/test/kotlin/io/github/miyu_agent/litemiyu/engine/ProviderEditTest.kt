package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.acp.Patch
import io.github.miyu_agent.litemiyu.acp.Provider
import io.github.miyu_agent.litemiyu.acp.Secret
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

/** 编辑一家供应商（[ProviderEdit]，终端编辑一家的窗按 `s`）：只交改了的几格，清空的是恢复成不写。 */
class ProviderEditTest {
    private fun provider(id: String, name: String, catalog: String?, driver: String?, url: String?) = Provider.parse(
        JSONObject()
            .put("id", id).put("name", name).put("catalog", catalog ?: JSONObject.NULL)
            .put("driver", driver ?: JSONObject.NULL).put("baseUrl", url ?: JSONObject.NULL)
            .put("key", "secret").put("usable", true).put("models", org.json.JSONArray()),
    )

    private val magpie = provider("magpie", "magpie", null, "openai-chat", "http://127.0.0.1:18961/v1")
    private val zen = provider("opencode", "OpenCode Zen🐱", "opencode", "openai-chat", "https://opencode.ai/zen/v1")

    @Test
    fun theFormStartsFromWhatTheCoreSays() {
        // 没写显示名的（名字就是编号）照终端空着，暗着写「留空时显示 ID」
        assertEquals(ProviderEdit.Form("", "http://127.0.0.1:18961/v1", "openai-chat"), ProviderEdit.initial(magpie))
        assertEquals(ProviderEdit.Form("OpenCode Zen🐱", "https://opencode.ai/zen/v1", "openai-chat"), ProviderEdit.initial(zen))
        // 推不出接口、地址的是空的（接口空着就是「继承默认设置」）
        assertEquals(ProviderEdit.Form("", "", ""), ProviderEdit.initial(provider("x", "x", null, null, null)))
    }

    @Test
    fun nothingChangedSendsNothing() {
        assertNull(ProviderEdit.change(magpie, ProviderEdit.initial(magpie), null))
        // 前后的空白不算改
        assertNull(ProviderEdit.change(zen, ProviderEdit.Form(" OpenCode Zen🐱 ", "https://opencode.ai/zen/v1  ", "openai-chat"), null))
    }

    @Test
    fun onlyTheChangedFieldsAreSent() {
        val c = ProviderEdit.change(magpie, ProviderEdit.Form("本机假模型 🚀", "http://127.0.0.1:18961/v1", "anthropic"), null)!!
        assertEquals(Patch.Set("本机假模型 🚀"), c.name)
        assertSame(Patch.Keep, c.baseUrl)
        assertEquals(Patch.Set("anthropic"), c.driver)
        assertSame(Patch.Keep, c.key)
        val json = c.toJson()
        assertEquals(setOf("id", "name", "driver"), json.keys().asSequence().toSet())
        assertEquals("magpie", json.getString("id"))
    }

    @Test
    fun emptyingAFieldPutsItBackToUnwritten() {
        // 清掉显示名称：名字回到编号；清掉地址：目录里的回到目录的地址；接口选「继承默认设置」
        val c = ProviderEdit.change(zen, ProviderEdit.Form("  ", "", ""), null)!!
        assertSame(Patch.Clear, c.name)
        assertSame(Patch.Clear, c.baseUrl)
        assertSame(Patch.Clear, c.driver)
        val json = c.toJson()
        assertEquals(true, json.isNull("name"))
        assertEquals(true, json.isNull("baseUrl"))
        assertEquals(true, json.isNull("driver"))
        assertEquals(false, json.has("key"))
    }

    @Test
    fun aNewKeyAloneIsAChangeAndGoesOutAsTheKey() {
        val c = ProviderEdit.change(magpie, ProviderEdit.initial(magpie), Secret("sk-fake-本机-🔑"))!!
        assertEquals("sk-fake-本机-🔑", c.toJson().getString("key"))
        assertEquals(setOf("id", "key"), c.toJson().keys().asSequence().toSet())
    }

    @Test
    fun theCoresFieldPicksWhereTheMessageGoes() {
        assertEquals("baseUrl", ProviderEdit.fieldOf("baseUrl"))
        assertEquals("name", ProviderEdit.fieldOf("name"))
        assertEquals("driver", ProviderEdit.fieldOf("driver"))
        assertEquals("key", ProviderEdit.fieldOf("key"))
        assertEquals("key", ProviderEdit.fieldOf("keyEnv"))
        // 配置读不懂、写不进、没有这一家：写在「保存」下面
        assertNull(ProviderEdit.fieldOf("config"))
        assertNull(ProviderEdit.fieldOf("id"))
        assertNull(ProviderEdit.fieldOf(null))
    }
}
