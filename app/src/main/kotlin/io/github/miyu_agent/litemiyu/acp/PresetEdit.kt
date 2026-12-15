package io.github.miyu_agent.litemiyu.acp

import org.json.JSONObject

// 编辑预设（docs/01 第二十九节，核心 05aa234 起，能力号 `presets` ≥ 3，只在 Android 的核心里有）：看一个预设的各项、新建、改名、删除、开关一项、
// 全开全关。写进配置的规矩同终端设置的预设页（同一份代码），对新开的会话生效。

/**
 * 一组（`groups` 的一项）：[group] 是第几组（0 内置工具、1 MCP 服务、2 技能、3 注入环境信息、4 记忆、5 已经没有的），[title] 是组名（第 5 组
 * 是 null：终端不写组名，接在最后），[on]/[total] 是组名后面暗色写的「开着的/一共」，[empty] 不是 null 的这一组一项都没有、画这一句。
 */
data class PresetGroup(val group: Int, val title: String?, val on: Int, val total: Int, val empty: String?)

/**
 * 一项（`features` 的一项）：[id] 是开关的编号（发 `presets/set` 用它），[label] 是要画的名字，[name] 是编号去掉 `mcp-`、`skill-` 的那一截
 * （终端写在窗的右上角）；[on] 勾没勾；[globalOff] 是 MCP 页、技能页里整个关着，或者随应用带的工具在「工具」页关着（核心 AD-109）；[missing] 是
 * 名单里写了、现在已经没有了；[note] 是名字后面那一句（核心写好的，例如「已在工具页关闭」；[warn] 为真用警示色）。
 */
data class PresetFeature(
    val id: String,
    val name: String,
    val label: String,
    val group: Int,
    val on: Boolean,
    val globalOff: Boolean,
    val missing: Boolean,
    val note: String?,
    val warn: Boolean,
) {
    companion object {
        fun parse(o: JSONObject): PresetFeature? {
            val id = o.str("id") ?: return null
            val name = o.str("name")?.takeIf { it.isNotBlank() } ?: id
            return PresetFeature(
                id = id,
                name = name,
                label = o.str("label")?.takeIf { it.isNotBlank() } ?: name,
                group = o.int("group") ?: 0,
                on = o.bool("on") == true,
                globalOff = o.bool("globalOff") == true,
                missing = o.bool("missing") == true,
                note = o.str("note")?.takeIf { it.isNotBlank() },
                warn = o.bool("warn") == true,
            )
        }
    }
}

/**
 * 一个预设的整页（`presets/tree`、`set`、`all` 的回答）：[words] 的 `nameRow` 是名字那一行的名字（也是改名的窗的标题），`toggleAll` 是全开全关
 * 按钮的字。`set`、`all` 另带 [changed]（写了没有）和 [said]（终端状态行那一句，没写的是 null）；`tree` 的两样都是 null。
 */
data class PresetTree(
    val preset: Preset,
    val groups: List<PresetGroup>,
    val features: List<PresetFeature>,
    val nameRow: String,
    val toggleAll: String,
    val changed: Boolean? = null,
    val said: String? = null,
) {
    /** 第 [group] 组的各项，照核心给的先后。 */
    fun of(group: Int): List<PresetFeature> = features.filter { it.group == group }

    /**
     * 现在有的各项是不是都开着（已经没有的那几项不管）：按钮点下去，有没开的就全开，都开着才全关（核心 `presets/all` 的规矩），
     * 按钮的字照这个写「全部开启」或「全部关闭」。一项都没有时算「没都开」。
     */
    val allOn: Boolean get() = features.filter { !it.missing }.let { l -> l.isNotEmpty() && l.all { it.on } }

    companion object {
        fun parse(o: JSONObject): PresetTree {
            val words = o.obj("words") ?: JSONObject()
            return PresetTree(
                preset = need(o.obj("preset")?.let(Preset::parse), "preset"),
                groups = need(o.arr("groups"), "groups").objects().map { g ->
                    PresetGroup(g.int("group") ?: 0, g.str("title")?.takeIf { it.isNotBlank() }, g.int("on") ?: 0, g.int("total") ?: 0, g.str("empty")?.takeIf { it.isNotBlank() })
                },
                features = need(o.arr("features"), "features").objects().mapNotNull(PresetFeature::parse),
                nameRow = words.str("nameRow").orEmpty(),
                toggleAll = words.str("toggleAll").orEmpty(),
                changed = o.bool("changed"),
                said = o.str("said")?.takeIf { it.isNotBlank() },
            )
        }
    }
}

/** 填名字的窗（`create`、`rename` 不带 `name` 时核心交回的 `ask`）：[title] 是窗的标题，[value] 是填好的原名（改名的才有）。 */
data class NameAsk(val title: String, val value: String?)

/**
 * `create`、`rename` 的回答：[done] 是写成了（`created`／`renamed`）；没写的带 [ask]（先问的）或者什么都不带（改成原来的名字）。写成了的 [preset]
 * 是新的那一个，[said] 是终端状态行那一句，[setting] 是设置列表里「默认预设」那一项的新样子（应用拿它换掉那一项）。
 */
data class PresetNamed(val done: Boolean, val ask: NameAsk?, val preset: Preset?, val said: String?, val setting: SettingItem?) {
    companion object {
        fun parse(o: JSONObject, flag: String): PresetNamed = PresetNamed(
            done = o.bool(flag) == true,
            ask = o.obj("ask")?.let { NameAsk(it.str("title").orEmpty(), it.str("value")) },
            preset = o.obj("preset")?.let(Preset::parse),
            said = o.str("said")?.takeIf { it.isNotBlank() },
            setting = o.obj("setting")?.let(SettingItem::parse),
        )
    }
}

/** 删除前问的（`delete` 带 `how: "ask"` 的回答）：[title]、[text] 和按钮的字 [choices]（「删除」「取消」，照先后）。 */
data class DeleteAsk(val title: String, val text: String?, val choices: List<String>)

/** `delete` 的回答：[deleted] 删了没有；先问的带 [ask]；删了的 [said] 是终端状态行那一句，[setting] 同 [PresetNamed.setting]。 */
data class PresetDeleted(val deleted: Boolean, val ask: DeleteAsk?, val said: String?, val setting: SettingItem?) {
    companion object {
        fun parse(o: JSONObject): PresetDeleted = PresetDeleted(
            deleted = o.bool("deleted") == true,
            ask = o.obj("ask")?.let { DeleteAsk(it.str("title").orEmpty(), it.str("text")?.takeIf { t -> t.isNotBlank() }, it.arr("choices")?.strings().orEmpty()) },
            said = o.str("said")?.takeIf { it.isNotBlank() },
            setting = o.obj("setting")?.let(SettingItem::parse),
        )
    }
}

/** 名字不合格（空、重名、太长、带不许的字、和自带的重名）：核心的话写在填名字的窗里、窗不关（终端红字写在窗下面）。 */
val RpcException.nameRefused: Boolean get() = (this as? SettingsException)?.field == "name"

/** 没有这个预设（别处删了、改了名）。 */
val RpcException.presetGone: Boolean get() = (this as? SettingsException)?.reason == SettingsReason.UNKNOWN_PRESET

/** 看预设 [preset] 的各项。 */
suspend fun AcpClient.presetTree(preset: String): PresetTree = extCall(PresetsApi.TREE, JSONObject().put("preset", preset), PresetTree::parse)

/** 新建：[name] 是 null 时只交回填名字的窗的标题（不写）；[base] 是 null（全开）或者 `bare`（全关）。 */
suspend fun AcpClient.createPreset(name: String?, base: String?): PresetNamed =
    extCall(PresetsApi.CREATE, JSONObject().put("name", name ?: JSONObject.NULL).put("base", base ?: JSONObject.NULL)) { PresetNamed.parse(it, "created") }

/** 改名：[name] 是 null 时先问（交回窗的标题和原名）。 */
suspend fun AcpClient.renamePreset(preset: String, name: String?): PresetNamed =
    extCall(PresetsApi.RENAME, JSONObject().put("preset", preset).put("name", name ?: JSONObject.NULL)) { PresetNamed.parse(it, "renamed") }

/** 删除：[how] 是 [SwitchHow.ASK] 时先问（不改东西），[SwitchHow.NOW] 当场删。 */
suspend fun AcpClient.deletePreset(preset: String, how: SwitchHow): PresetDeleted =
    extCall(PresetsApi.DELETE, JSONObject().put("preset", preset).put("how", how.wire), PresetDeleted::parse)

/** 把编号是 [feature] 的那一项开成 [on]（已经没有的那一项不看 [on]，从名单里去掉）；回答是改完的整页。 */
suspend fun AcpClient.setPresetFeature(preset: String, feature: String, on: Boolean): PresetTree =
    extCall(PresetsApi.SET, JSONObject().put("preset", preset).put("feature", feature).put("on", on), PresetTree::parse)

/** 全开全关（有没开的就全开，都开着才全关；已经没有的不管）。 */
suspend fun AcpClient.togglePresetAll(preset: String): PresetTree = extCall(PresetsApi.ALL, JSONObject().put("preset", preset), PresetTree::parse)
