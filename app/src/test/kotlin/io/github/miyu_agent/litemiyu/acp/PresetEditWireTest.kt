package io.github.miyu_agent.litemiyu.acp

import io.github.miyu_agent.litemiyu.engine.MenuPlan
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 编辑预设的报文（docs/01 第二十九节）。形状照核心 05aa234 的约定（帮手一百二十五 `h125/contract-changes.md` 第一节的例子，`h125/play_presets125.py` 实测过）；
 * 旧的核心（`presets` < 3）不出编辑的入口。
 */
class PresetEditWireTest {
    private val tree = JSONObject(
        """{"preset":{"id":"只读📖","name":"只读📖","builtin":false,"default":true},
           "groups":[{"group":0,"title":"内置工具","on":1,"total":12,"empty":null},{"group":1,"title":"MCP 服务","on":0,"total":1,"empty":null},
             {"group":2,"title":"技能","on":0,"total":0,"empty":"还没有技能"},{"group":3,"title":"注入环境信息","on":7,"total":7,"empty":null},
             {"group":4,"title":"记忆","on":1,"total":1,"empty":null},{"group":5,"title":null,"on":1,"total":1,"empty":null}],
           "features":[
             {"id":"read","name":"read","label":"读取","group":0,"on":true,"globalOff":false,"missing":false,"note":null,"warn":false},
             {"id":"mcp-files","name":"files","label":"files","group":1,"on":false,"globalOff":true,"missing":false,"note":"已在 MCP 页关闭","warn":false},
             {"id":"old_tool","name":"old_tool","label":"old_tool","group":5,"on":true,"globalOff":false,"missing":true,"note":"已不存在，Enter 移除","warn":true}],
           "words":{"nameRow":"名称","toggleAll":"全开/全关"}}""",
    )

    @Test
    fun theAllButtonSaysWhatItDoesNext() {
        // 有一项没开：按下去是全开；已经没有的那项（开着、也不算）不管
        val t = PresetTree.parse(tree)
        assertFalse(t.allOn)
        val features = t.features.map { if (it.missing) it.copy(on = false) else it.copy(on = true) }
        assertTrue(t.copy(features = features).allOn)
        // 一项都没有（或者只剩已经没有的）：算没都开，按钮写「全部开启」
        assertFalse(t.copy(features = emptyList()).allOn)
        assertFalse(t.copy(features = t.features.filter { it.missing }).allOn)
    }

    @Test
    fun aPresetsPageAsTheCoreDrawsIt() {
        val t = PresetTree.parse(tree)
        assertEquals(Preset("只读📖", "只读📖", builtin = false, default = true), t.preset)
        assertEquals(listOf(0, 1, 2, 3, 4, 5), t.groups.map { it.group })
        // 第 5 组没有组名（终端不写），空的那一组带「还没有…」
        assertNull(t.groups[5].title)
        assertEquals("还没有技能", t.groups[2].empty)
        assertNull(t.groups[0].empty)
        assertEquals(1 to 12, t.groups[0].on to t.groups[0].total)
        val files = t.of(1).single()
        assertEquals("mcp-files", files.id)
        assertEquals("files", files.name)
        assertTrue(files.globalOff)
        assertFalse(files.warn)
        assertEquals("已在 MCP 页关闭", files.note)
        val gone = t.of(5).single()
        assertTrue(gone.missing)
        assertTrue(gone.warn)
        assertEquals("名称", t.nameRow)
        assertEquals("全开/全关", t.toggleAll)
        // tree 不带 changed、said；set、all 带
        assertNull(t.changed)
        assertNull(t.said)
        val set = PresetTree.parse(JSONObject(tree.toString()).put("changed", true).put("said", "已保存"))
        assertEquals(true, set.changed)
        assertEquals("已保存", set.said)
        val same = PresetTree.parse(JSONObject(tree.toString()).put("changed", false).put("said", JSONObject.NULL))
        assertEquals(false, same.changed)
        assertNull(same.said)
    }

    @Test
    fun createRenameDeleteAnswers() {
        val ask = PresetNamed.parse(JSONObject("""{"created":false,"ask":{"title":"基于「无功能」新建：名称"}}"""), "created")
        assertFalse(ask.done)
        assertEquals(NameAsk("基于「无功能」新建：名称", null), ask.ask)
        val setting = """{"key":"sessions.default","label":"默认预设","kind":"choice","value":"写代码🖥","isDefault":false,
            "choices":[{"value":"full","label":"全部功能"},{"value":"bare","label":"无功能"},{"value":"写代码🖥","label":"写代码🖥"}]}"""
        val created = PresetNamed.parse(JSONObject("""{"created":true,"preset":{"id":"写代码🖥","name":"写代码🖥","builtin":false,"default":false},"said":"已新建「写代码🖥」","setting":$setting}"""), "created")
        assertTrue(created.done)
        assertEquals("写代码🖥", created.preset?.id)
        assertEquals("已新建「写代码🖥」", created.said)
        assertEquals("sessions.default", created.setting?.key)
        assertEquals(3, created.setting?.choices?.size)
        val rename = PresetNamed.parse(JSONObject("""{"renamed":false,"ask":{"title":"名称","value":"写代码💻"}}"""), "renamed")
        assertEquals(NameAsk("名称", "写代码💻"), rename.ask)
        // 改成原来的名字：什么都不写，没有 ask
        val unchanged = PresetNamed.parse(JSONObject("""{"renamed":false,"preset":{"id":"写代码💻","name":"写代码💻","builtin":false,"default":false},"said":null}"""), "renamed")
        assertFalse(unchanged.done)
        assertNull(unchanged.ask)
        assertNull(unchanged.said)
        val del = PresetDeleted.parse(JSONObject("""{"deleted":false,"ask":{"title":"删除「只读📖」？","text":"已开始的会话不受影响","choices":["删除","取消"]}}"""))
        assertEquals(DeleteAsk("删除「只读📖」？", "已开始的会话不受影响", listOf("删除", "取消")), del.ask)
        val gone = PresetDeleted.parse(JSONObject("""{"deleted":true,"said":"已删除「只读📖」","setting":$setting}"""))
        assertTrue(gone.deleted)
        assertEquals("已删除「只读📖」", gone.said)
    }

    @Test
    fun nameErrorsStayInTheWindowOthersDoNot() {
        fun err(field: String, reason: String) = SettingsException.from(RpcException(-32602, "x", JSONObject().put("field", field).put("reason", reason)))
        for (r in listOf("name_empty", "name_built_in", "name_bad", "name_taken")) assertTrue(r, err("name", r).nameRefused)
        assertFalse(err("preset", "built_in").nameRefused)
        assertTrue(err("preset", "unknown_preset").presetGone)
        assertFalse(err("config", "config_broken").presetGone)
        assertFalse(RpcException(-32603, "没存成：磁盘满", JSONObject().put("reason", "internal")).let(SettingsException::from).nameRefused)
    }

    @Test
    fun onlyAThreeEditsAndTheOldPageStays() {
        assertFalse(MenuPlan.presetsEditable(0))
        assertFalse(MenuPlan.presetsEditable(1))
        assertFalse(MenuPlan.presetsEditable(2))
        assertTrue(MenuPlan.presetsEditable(3))
        assertTrue(MenuPlan.presetsEditable(4))
        val caps = AgentCapabilities.parse(JSONObject("""{"_meta":{"litemiyu":{"presets":3,"mcp":1}}}"""))
        assertEquals(3, caps.presetsVersion)
    }
}
