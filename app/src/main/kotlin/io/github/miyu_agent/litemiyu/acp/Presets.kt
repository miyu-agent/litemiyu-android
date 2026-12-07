package io.github.miyu_agent.litemiyu.acp

import org.json.JSONObject

// 预设和 MCP 服务（docs/01 第二十五到二十七节，核心 2eab856 起，只在 Android 的核心里有）：列预设、开会话时指定预设、会话里换预设，
// MCP 服务的列表和开关。能力号在握手的 `_meta.litemiyu.presets`、`mcp`（[AgentCapabilities]）；没有的核心不调这些方法。

/** 一个预设（`_litemiyu/presets/list` 的一项）：[id] 是编号（开会话、换预设、`sessions.default` 用它），[name] 是终端写的名字。 */
data class Preset(val id: String, val name: String, val builtin: Boolean, val default: Boolean) {
    companion object {
        /** `{"id", "name", "builtin", "default"}`（列表的一项、编辑预设的回答里的 `preset`）；没有编号的是 null。 */
        fun parse(p: JSONObject): Preset? {
            val id = p.str("id") ?: return null
            return Preset(id, p.str("name")?.takeIf { it.isNotBlank() } ?: id, p.bool("builtin") == true, p.bool("default") == true)
        }
    }
}

/** 终端在名字后面暗色写的几个记号（照界面语言）：自带、默认、当前会话，和记号之间的分隔。 */
data class PresetMarks(val builtin: String, val default: String, val current: String, val join: String)

/**
 * 预设的列表：次序同终端 `/preset` 的框（自带的两个在前，自己定义的照名字排）。[default] 是实际用的默认预设的编号；配置里写的默认预设
 * 已经没有了的照终端当成 `full`，[missingDefault] 是写的那个名字。
 */
data class PresetList(val presets: List<Preset>, val default: String, val missingDefault: String?, val marks: PresetMarks) {
    /** 预设 [p] 名字后面的记号（照终端 `ui/preset_list.rs`：自带、默认、当前会话，有哪个写哪个）；[current] 是这个会话用的预设的编号。 */
    fun marksOf(p: Preset, current: String?): List<String> = listOfNotNull(
        marks.builtin.takeIf { p.builtin },
        marks.default.takeIf { p.default },
        marks.current.takeIf { current != null && p.id == current },
    )

    companion object {
        fun parse(o: JSONObject): PresetList {
            val m = o.obj("marks") ?: JSONObject()
            return PresetList(
                presets = need(o.arr("presets"), "presets").objects().mapNotNull(Preset::parse),
                default = o.str("default").orEmpty(),
                missingDefault = o.str("missingDefault"),
                marks = PresetMarks(m.str("builtin").orEmpty(), m.str("default").orEmpty(), m.str("current").orEmpty(), m.str("join") ?: " · "),
            )
        }
    }
}

/** `_litemiyu/session/preset` 的 `how`：先问（有可压缩的内容时核心不换、回要问的那一句），还是当场换。 */
enum class SwitchHow(val wire: String) { ASK("ask"), NOW("now") }

/** `_litemiyu/session/preset` 的回答（docs/01 第二十六节）。 */
sealed interface PresetSwitch {
    /** 会话里有可压缩的内容，核心没换：照终端问 [text]，三个选项 [choices]（确认、压缩并切换、取消，照核心的语言）。 */
    data class Ask(val text: String, val choices: List<String>) : PresetSwitch

    /**
     * 换成了（[changed]，[said] 是正文那一行旁白）或者选的就是现在用的那一个（[changed] 为假、[said] 是 null）。[default] 为真的是同时
     * 记成了默认预设；记不成的照样换了，[defaultError] 是给人看的话。
     */
    data class Done(val changed: Boolean, val preset: SessionPreset?, val said: String?, val default: Boolean, val defaultError: String?) : PresetSwitch

    companion object {
        fun parse(o: JSONObject): PresetSwitch {
            o.obj("ask")?.let { a -> return Ask(a.str("text").orEmpty(), a.arr("choices")?.strings().orEmpty()) }
            return Done(
                changed = o.bool("changed") == true,
                preset = o.obj("preset")?.let(SessionPreset::parse),
                said = o.str("said")?.takeIf { it.isNotBlank() },
                default = o.bool("default") == true,
                defaultError = o.str("defaultError")?.takeIf { it.isNotBlank() },
            )
        }
    }
}

/**
 * 一个 MCP 服务（`_litemiyu/mcp/list` 的一项）：[reach] 是 `command` 或 `url`，[what] 是命令行或网址，[tools] 是上次列到几件工具（没起过的
 * null），[on] 是开关，[state] 是终端那一行的状态（核心照语言拼好）。密钥、环境变量、请求头核心不给。
 */
data class McpServer(val name: String, val reach: String, val what: String, val tools: Int?, val on: Boolean, val state: String) {
    companion object {
        fun parse(o: JSONObject): McpServer? {
            val name = o.str("name") ?: return null
            return McpServer(name, o.str("reach").orEmpty(), o.str("what").orEmpty(), o.int("tools"), o.bool("on") != false, o.str("state").orEmpty())
        }
    }
}

/** MCP 服务的列表：照配置里的先后；[broken] 是写错的，一行一句（字同终端 MCP 页）。两样都空的是一个服务都没有。 */
data class McpList(val servers: List<McpServer>, val broken: List<String>) {
    val empty: Boolean get() = servers.isEmpty() && broken.isEmpty()
}

/** 列预设（不联网，当场回）。 */
suspend fun AcpClient.presets(): PresetList = extCall(PresetsApi.LIST, JSONObject(), PresetList::parse)

/**
 * 会话 [sessionId] 换成预设 [preset]（同终端 `/preset`：[default] 为真是回车，同时记成默认预设；假是 `s`，只换这个会话）。排在在跑的那一轮
 * 后面：一轮在跑时这个请求等这一轮结束才回。换成了的核心在回答以前另发一条 [AcpEvent.PresetChanged]。
 */
suspend fun AcpClient.switchPreset(sessionId: String, preset: String, default: Boolean, how: SwitchHow): PresetSwitch =
    extCall(PresetsApi.SWITCH, JSONObject().put("sessionId", sessionId).put("preset", preset).put("how", how.wire).put("default", default), PresetSwitch::parse)

/** MCP 服务的列表。 */
suspend fun AcpClient.mcpServers(): McpList = extCall(PresetsApi.MCP_LIST, JSONObject()) {
    McpList(need(it.arr("servers"), "servers").objects().mapNotNull(McpServer::parse), it.arr("broken")?.strings().orEmpty())
}

/** 开、关一个 MCP 服务（写配置的 `features.mcp-<名字>`），交回改完的那一项。全部会话的下一轮生效。 */
suspend fun AcpClient.setMcp(name: String, on: Boolean): McpServer =
    extCall(PresetsApi.MCP_SET, JSONObject().put("name", name).put("on", on)) { need(McpServer.parse(need(it.obj("server"), "server")), "server") }

/** 出错的照设置扩展的规矩抛 [SettingsException]（带 `data.reason` 的）或者 [RpcException]。 */
internal suspend fun <T> AcpClient.extCall(method: String, params: JSONObject, read: (JSONObject) -> T): T {
    val result = try {
        call(method, params)
    } catch (e: RpcException) {
        throw SettingsException.from(e)
    }
    return decode(method) { read(resultObject(method, result)) }
}

object PresetsApi {
    const val LIST = "_litemiyu/presets/list"
    const val SWITCH = "_litemiyu/session/preset"
    const val MCP_LIST = "_litemiyu/mcp/list"
    const val MCP_SET = "_litemiyu/mcp/set"

    /** 换预设的通知（同名）：换成了以后、回答以前。 */
    const val NOTE = "_litemiyu/session/preset"

    /** 编辑预设（docs/01 第二十九节，能力号 3 起）。 */
    const val TREE = "_litemiyu/presets/tree"
    const val CREATE = "_litemiyu/presets/create"
    const val RENAME = "_litemiyu/presets/rename"
    const val DELETE = "_litemiyu/presets/delete"
    const val SET = "_litemiyu/presets/set"
    const val ALL = "_litemiyu/presets/all"

    /** 会话钉着的预设被改了、被删了（通知）：只换「这个会话」里那一行，正文里不画东西。 */
    const val STATE = "_litemiyu/session/preset/state"

    /** 能在会话里换预设的能力号（1 只能列、开会话时指定）。 */
    const val SWITCH_VERSION = 2

    /** 能编辑预设（看各项、新建、改名、删除、开关）的能力号。 */
    const val EDIT_VERSION = 3
}
