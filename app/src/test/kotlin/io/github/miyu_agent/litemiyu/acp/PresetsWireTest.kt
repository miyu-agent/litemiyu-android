package io.github.miyu_agent.litemiyu.acp

import io.github.miyu_agent.litemiyu.engine.AppRun
import io.github.miyu_agent.litemiyu.engine.MenuPlan
import io.github.miyu_agent.litemiyu.engine.SlashCommands
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 预设、MCP、被忽略的配置项的报文（docs/01 第二十五到二十八节）。形状照核心 2eab856 的真实收发（帮手一百一十四 `h114/walk/head.jsonl`）和约定里的例子；
 * 没有能力号的旧核心不出入口（[MenuPlan]、`/preset`）。
 */
class PresetsWireTest {
    private val listed = JSONObject(
        """{"default":"只读📖","marks":{"builtin":"自带","current":"当前会话","default":"默认","join":" · "},"missingDefault":null,
            "presets":[{"builtin":true,"default":false,"id":"full","name":"全部功能"},{"builtin":true,"default":false,"id":"bare","name":"无功能"},
            {"builtin":false,"default":true,"id":"只读📖","name":"只读📖"}]}""",
    )

    @Test
    fun presetListAndTheTerminalsMarks() {
        val l = PresetList.parse(listed)
        assertEquals(listOf("full", "bare", "只读📖"), l.presets.map { it.id })
        assertEquals("只读📖", l.default)
        assertNull(l.missingDefault)
        val (full, _, mine) = l.presets
        // 照终端拼：自带、默认、当前会话，有哪个写哪个
        assertEquals("自带 · 当前会话", l.marksOf(full, "full").joinToString(l.marks.join))
        assertEquals(listOf("默认"), l.marksOf(mine, "bare"))
        assertEquals(listOf("默认", "当前会话"), l.marksOf(mine, "只读📖"))
        // 写的默认预设没有了：照终端当成 full，另给写的名字
        val gone = PresetList.parse(JSONObject(listed.toString().replace("\"missingDefault\":null", "\"missingDefault\":\"不见了🐚\"")))
        assertEquals("不见了🐚", gone.missingDefault)
    }

    @Test
    fun theThreeSwitchAnswers() {
        val ask = PresetSwitch.parse(JSONObject("""{"ask":{"choices":["确认","压缩并切换","取消"],"text":"会话中切换预设会导致缓存断裂，确认要继续吗？"},"changed":false}"""))
        assertEquals(PresetSwitch.Ask("会话中切换预设会导致缓存断裂，确认要继续吗？", listOf("确认", "压缩并切换", "取消")), ask)
        val done = PresetSwitch.parse(JSONObject("""{"changed":true,"default":true,"preset":{"id":"bare","name":"无功能","state":"same"},"said":"预设已换成「无功能」"}"""))
        assertEquals(PresetSwitch.Done(true, SessionPreset("bare", "无功能", "same"), "预设已换成「无功能」", true, null), done)
        val same = PresetSwitch.parse(JSONObject("""{"changed":false,"default":false,"preset":{"id":"bare","name":"无功能","state":"same"},"said":null}"""))
        assertEquals(PresetSwitch.Done(false, SessionPreset("bare", "无功能", "same"), null, false, null), same)
        val failed = PresetSwitch.parse(JSONObject("""{"changed":true,"default":true,"preset":{"id":"bare","name":"无功能","state":"same"},"said":"预设已换成「无功能」","defaultError":"没存成：只读的文件系统"}"""))
        assertEquals("没存成：只读的文件系统", (failed as PresetSwitch.Done).defaultError)
    }

    @Test
    fun mcpServersCarryNoSecretsAndBrokenLines() {
        val o = JSONObject(
            """{"broken":["config.toml 第 9 行的 MCP 服务配置无效（名字的写法不符合要求）"],"servers":[
                {"name":"files","on":true,"reach":"command","state":"命令 python3 /srv/文件📁.py · 尚未启动过","tools":null,"what":"python3 /srv/文件📁.py"},
                {"name":"tracker","on":false,"reach":"url","state":"网址 https://mcp.example.invalid/mcp · 上次获取到 12 个工具","tools":12,"what":"https://mcp.example.invalid/mcp"}]}""",
        )
        val l = McpList(o.getJSONArray("servers").objects().mapNotNull(McpServer::parse), o.getJSONArray("broken").strings())
        assertEquals(listOf("files", "tracker"), l.servers.map { it.name })
        assertNull(l.servers[0].tools)
        assertEquals(12, l.servers[1].tools)
        assertFalse(l.servers[1].on)
        assertEquals("命令 python3 /srv/文件📁.py · 尚未启动过", l.servers[0].state)
        assertFalse(l.empty)
        assertTrue(McpList(emptyList(), emptyList()).empty)
        // 只有写错的也算有（终端照样列 MCP 页）
        assertFalse(McpList(emptyList(), listOf("config.toml 第 3 行…")).empty)
    }

    @Test
    fun capabilitiesOldAndNew() {
        val old = AgentCapabilities.parse(JSONObject("""{"loadSession":true,"_meta":{"litemiyu":{"settings":1,"skills":1}}}"""))
        assertNull(old.presetsVersion)
        assertNull(old.mcpVersion)
        assertNull(old.ignoredVersion)
        val new = AgentCapabilities.parse(JSONObject("""{"_meta":{"litemiyu":{"mcp":1,"presets":2,"ignored":1}}}"""))
        assertEquals(2, new.presetsVersion)
        assertEquals(1, new.mcpVersion)
        assertEquals(1, new.ignoredVersion)
    }

    @Test
    fun unknownReasonsAreRecognised() {
        assertEquals(SettingsReason.UNKNOWN_PRESET, SettingsReason.of("unknown_preset"))
        assertEquals(SettingsReason.UNKNOWN_SERVER, SettingsReason.of("unknown_server"))
    }

    @Test
    fun theMenuOnlyListsWhatTheCoreDeclared() {
        // 旧的核心：照原来，只有技能（带了的）
        assertEquals(listOf(MenuPlan.Extra.SKILLS), MenuPlan.extras(presets = 0, mcp = false, mcpEmpty = null, skills = true))
        assertEquals(emptyList<MenuPlan.Extra>(), MenuPlan.extras(0, false, null, false))
        // 新的核心：终端的先后，预设、MCP、技能；一个服务都没有、还没取到的不列 MCP
        assertEquals(listOf(MenuPlan.Extra.PRESETS, MenuPlan.Extra.MCP, MenuPlan.Extra.SKILLS), MenuPlan.extras(2, true, false, true))
        assertEquals(listOf(MenuPlan.Extra.PRESETS, MenuPlan.Extra.SKILLS), MenuPlan.extras(2, true, true, true))
        assertEquals(listOf(MenuPlan.Extra.PRESETS, MenuPlan.Extra.SKILLS), MenuPlan.extras(1, true, null, true))
        // 被忽略的配置项：没有能力号的一行都不画
        val lines = listOf("config.toml 中的配置项 ui.nope 无效，已忽略（没有这个配置项）", "config.toml 中的配置项 sessions.default 无效，已忽略（没有名为「不见了🐚」的预设）")
        assertEquals(emptyList<String>(), MenuPlan.ignored(false, lines))
        assertEquals(lines, MenuPlan.ignored(true, lines))
        assertEquals(emptyList<String>(), MenuPlan.ignored(true, emptyList()))
    }

    @Test
    fun presetCommandOnlyWithSwitchingAndNamedLikeTheTerminal() {
        assertFalse(SlashCommands.available(AppRun.PRESET, undo = true, restore = true, rename = true, presets = 0))
        assertFalse(SlashCommands.available(AppRun.PRESET, undo = true, restore = true, rename = true, presets = 1))
        assertTrue(SlashCommands.available(AppRun.PRESET, undo = true, restore = true, rename = true, presets = 2))
        // 旧核心的命令列表里没有 /preset，打出来同「命令不存在」
        val menu = SlashCommands.merge(emptyList(), has = { SlashCommands.available(it, true, true, true, 0) }) { "x" to null }
        assertNull(SlashCommands.find("preset", menu))
        val l = PresetList.parse(listed)
        assertEquals("bare", SlashCommands.presetNamed("BARE", l)?.id)
        assertEquals("full", SlashCommands.presetNamed("全部功能", l)?.id)
        // 表情、标点不算（同终端的搜索）
        assertEquals("只读📖", SlashCommands.presetNamed("只读", l)?.id)
        assertNull(SlashCommands.presetNamed("没有这个🙃", l))
        assertNull(SlashCommands.presetNamed("🙃", l))
    }
}
