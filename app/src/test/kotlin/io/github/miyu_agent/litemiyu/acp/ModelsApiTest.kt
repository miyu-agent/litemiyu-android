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

/** 模型这一层（docs/01 第四节）：假对端回的是真核心 296f507 的抄录（[Walk296]）。 */
class ModelsApiTest {
    private val h = AcpHarness()
    private val api get() = h.client.settings

    @After
    fun tearDown() = h.close()

    /** 对端收下一个请求、核对方法名，照抄录回，交回请求的参数。 */
    private fun replay(method: String, recorded: JSONObject): JSONObject {
        val m = h.expect(method)
        if (recorded.has("error")) {
            val e = recorded.getJSONObject("error")
            h.peer.error(m.getLong("id"), e.getInt("code"), e.getString("message"), e.opt("data"))
        } else {
            h.peer.result(m.getLong("id"), recorded.get("result"))
        }
        return m.getJSONObject("params")
    }

    @Test
    fun listReadsTheFiveFactsAndReported() = acpTest {
        val got = async { api.providers() }
        replay("_litemiyu/providers/list", Walk296.models("providers-list"))
        val p = got.await().providers.single()
        assertFalse(p.reported)
        val m = p.models.single()
        val f = m.facts!!
        assertEquals(listOf("text", "image"), f.inputs.value)
        assertEquals(listOf("text", "image"), f.inputs.own)
        assertEquals(listOf("text"), f.inputs.inherited)
        assertEquals("默认", f.inputs.sourceLabel)
        assertEquals(128000L, f.window.own)
        assertNull(f.window.inherited)
        assertNull(f.maxOutput.value)
        assertFalse(f.maxOutput.isOwn)
        assertNull(f.effort.value)
        assertTrue(f.temperature.supported)
        assertNull(f.temperature.value)
    }

    @Test
    fun addSendsWhatWasTypedAndReadsTheNewModel() = acpTest {
        val name = "组织/我的模型🚀"
        val got = async {
            api.addModel(
                ModelChange("fake", name, inputs = Patch.Set(listOf("text")), window = Patch.Set("64k"), maxOutput = Patch.Set("1234"), temperature = Patch.Set("0.3")),
            )
        }
        val sent = replay("_litemiyu/models/add", Walk296.models("models-add"))
        // 和真核心收到的一样（窗口照写的字、最大输出是整数、温度是数）
        val recorded = Walk296.params(Walk296.models("models-add"))
        for (k in listOf("provider", "model", "window", "maxOutput", "temperature")) assertEquals(k, recorded.get(k), sent.get(k))
        assertEquals(listOf("text"), sent.getJSONArray("inputs").strings())
        assertFalse(sent.has("effort"))
        val m = got.await().models.single { it.id == name }
        assertTrue(m.custom)
        assertEquals(64000L, m.facts!!.window.own)
        assertEquals(0.3, m.facts.temperature.own!!, 1e-9)
    }

    @Test
    fun clearSendsNullAndEmptyInputsAreAList() = acpTest {
        val got = async { api.updateModel(ModelChange("fake", "m1", window = Patch.Clear, inputs = Patch.Set(listOf("text", "image", "pdf")))) }
        val sent = replay("_litemiyu/models/update", Walk296.models("models-update"))
        assertTrue(sent.isNull("window"))
        assertEquals(listOf("text", "image", "pdf"), sent.getJSONArray("inputs").strings())
        assertFalse(sent.has("temperature"))
        assertEquals(listOf("text", "image", "pdf"), got.await().models.first { it.id == "m1" }.facts!!.inputs.own)
    }

    @Test
    fun refusalsCarryTheFieldAndReason() = acpTest {
        suspend fun refused(tag: String, call: suspend () -> Unit): SettingsException {
            val d = async { runCatching { call() }.exceptionOrNull() }
            replay(Walk296.models(tag).getJSONObject("request").getString("method"), Walk296.models(tag))
            return d.await() as? SettingsException ?: throw AssertionError("not a SettingsException for $tag")
        }
        val taken = refused("models-add-taken") { api.addModel(ModelChange("fake", "组织/我的模型🚀")) }
        assertEquals(SettingsReason.ID_TAKEN, taken.reason)
        assertEquals("model", taken.field)
        assertEquals("组织/我的模型🚀 已存在", taken.message)
        val window = refused("models-add-badwindow") { api.addModel(ModelChange("fake", "x", window = Patch.Set("很大"))) }
        assertEquals("window", window.field)
        assertEquals("请输入数字", window.message)
        val unknown = refused("models-update-unknown") { api.updateModel(ModelChange("fake", "没有的")) }
        assertEquals(SettingsReason.UNKNOWN_MODEL, unknown.reason)
        val listed = refused("models-remove-listed") { api.removeModel("fake", "m1") }
        assertEquals(SettingsReason.NOT_CUSTOM, listed.reason)
        assertEquals("只能删除手动添加的模型", listed.message)
    }

    @Test
    fun aReportedProviderLeavesTheAddedModelOut() = acpTest {
        val got = async { api.addModel(ModelChange("fake", "手加的🙈")) }
        replay("_litemiyu/models/add", Walk296.models("models-add-hidden"))
        val p = got.await()
        assertTrue(p.reported)
        assertFalse(p.models.any { it.id == "手加的🙈" })
    }

    @Test
    fun capabilitiesReadModelsAndRename() {
        val init = Walk296.models("initialize").getJSONObject("result")
        val caps = AgentCapabilities.parse(init.getJSONObject("agentCapabilities"))
        assertEquals(1, caps.modelsVersion)
        assertEquals(1, caps.renameVersion)
    }

    @Test
    fun onModelsTwoAnAddedModelIsListedFirstAndSelectable() = acpTest {
        val caps = AgentCapabilities.parse(Walk16.custom("initialize").getJSONObject("result").getJSONObject("agentCapabilities"))
        assertEquals(2, caps.modelsVersion)
        val got = async { api.addModel(ModelChange("fakevendor", "组织/我的模型🚀")) }
        replay("_litemiyu/models/add", Walk16.custom("models-add"))
        val p = got.await()
        assertTrue(p.reported)
        val first = p.models.first()
        assertEquals("组织/我的模型🚀", first.id)
        assertTrue(first.custom)
        assertTrue(first.selectable)
    }

    @Test
    fun sessionUsageCarriesCompactionsAndCacheBreaks() {
        val compact = Walk16.counts("compact")
        val metas = compact.getJSONArray("notifications").objects()
            .mapNotNull { it.optJSONObject("params")?.optJSONObject("update")?.optJSONObject("_meta")?.optJSONObject("litemiyu")?.optJSONObject("session") }
        val last = SessionUsage.parse(metas.last())!!
        assertEquals(1L, last.compactions)
        assertEquals(0L, last.cacheBreaks)
    }
}
