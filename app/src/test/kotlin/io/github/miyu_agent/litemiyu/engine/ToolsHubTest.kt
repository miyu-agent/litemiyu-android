package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.acp.AgentCapabilities
import io.github.miyu_agent.litemiyu.acp.json
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 设置里「工具」那一页（随应用带的工具的开关，[ToolsHub]）：`_litemiyu/tools/list`、`tools/set`（核心 AD-107，握手能力号 `tools: 1`）。
 * 形状照核心 `lm2-ui/src/remote/tools.rs` 和它的测试 `remote/tests/tools.rs`。
 */
class ToolsHubTest {
    @Test
    fun bundledToolsListAndSetFollowTheCore() = harness { _ ->
        extraCaps = mapOf("tools" to 1)
        val peer = open()
        val hub = ToolsHub(engine.scope) { engine.client }
        hub.load()
        peer.result(peer.expect("_litemiyu/tools/list").get("id"), json("""{"tools":[{"name":"web","shown":"联网🌐","summary":"搜索网页、读取网页","on":true}]}"""))
        val got = await("list", read = { hub.state.value }) { it.list != null }.list!!
        assertEquals(listOf("web"), got.map { it.name })
        assertEquals("联网🌐", got.single().shown)
        hub.set("web", false)
        val set = peer.expect("_litemiyu/tools/set")
        assertEquals("web", set.getJSONObject("params").getString("name"))
        assertEquals(false, set.getJSONObject("params").getBoolean("on"))
        peer.result(set.get("id"), json("""{"tool":{"name":"web","shown":"联网🌐","summary":"搜索网页、读取网页","on":false}}"""))
        val after = await("set", read = { hub.state.value }) { it.busy == null && it.list?.single()?.on == false }
        assertNull(after.error)
        // 核心回错（没有这件工具）：写核心的原话，列表照核心再取一次
        hub.set("web", true)
        val bad = peer.expect("_litemiyu/tools/set")
        peer.error(bad.get("id"), -32602, "没有这件工具", json("""{"field":"name","reason":"unknown_tool"}"""))
        peer.result(peer.expect("_litemiyu/tools/list").get("id"), json("""{"tools":[]}"""))
        val err = await("error", read = { hub.state.value }) { it.error != null && it.busy == null }
        assertEquals("没有这件工具", err.error)
        assertEquals(emptyList<String>(), err.list!!.map { it.name })
    }

    @Test
    fun thePageIsListedOnlyWhenTheCoreHasItAndSomethingIsInIt() {
        assertFalse(AgentCapabilities.parse(JSONObject("""{"_meta":{"litemiyu":{"settings":1,"skills":1}}}""")).toolsVersion != null)
        assertEquals(1, AgentCapabilities.parse(JSONObject("""{"_meta":{"litemiyu":{"settings":1,"tools":1}}}""")).toolsVersion)
        // 同 MCP：取到以前、取到的是空表的不列
        assertEquals(listOf(MenuPlan.Extra.SKILLS), MenuPlan.extras(presets = 0, mcp = false, mcpEmpty = null, skills = true, tools = true, toolsEmpty = null))
        assertEquals(listOf(MenuPlan.Extra.SKILLS), MenuPlan.extras(presets = 0, mcp = false, mcpEmpty = null, skills = true, tools = true, toolsEmpty = true))
        assertEquals(listOf(MenuPlan.Extra.SKILLS, MenuPlan.Extra.TOOLS), MenuPlan.extras(presets = 0, mcp = false, mcpEmpty = null, skills = true, tools = true, toolsEmpty = false))
        assertEquals(emptyList<MenuPlan.Extra>(), MenuPlan.extras(presets = 0, mcp = false, mcpEmpty = null, skills = false, tools = false, toolsEmpty = false))
    }
}
