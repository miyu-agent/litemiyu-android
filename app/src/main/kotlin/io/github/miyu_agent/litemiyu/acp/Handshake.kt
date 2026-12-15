package io.github.miyu_agent.litemiyu.acp

import org.json.JSONObject

/** 一方的名字和版本（规范的 Implementation）。 */
data class Implementation(val name: String, val title: String?, val version: String?) {
    fun toJson(): JSONObject = jsonOf("name" to name, "title" to title, "version" to (version ?: ""))

    companion object {
        fun parse(o: JSONObject?): Implementation? =
            o?.str("name")?.let { Implementation(it, o.str("title"), o.str("version")) }
    }
}

/**
 * 应用在 initialize 里声明的能力。核心只看三样（不是 null 就算声明了）：
 * - [forms]：`elicitation.form`，核心的 ask_user 才会转成 elicitation/create 来问；不声明时每道题都按「没答」交给模型。
 * - [notices]：`session.notices`，核心才发 notice。
 * - [compaction]：`session.compaction`，核心才发 compaction_update。
 *
 * 文件读写、终端一律声明不支持：核心自己读写文件、跑命令。
 */
data class ClientCapabilities(
    val forms: Boolean = true,
    val notices: Boolean = true,
    val compaction: Boolean = true,
) {
    fun toJson(): JSONObject {
        val o = JSONObject()
            .put("fs", JSONObject().put("readTextFile", false).put("writeTextFile", false))
            .put("terminal", false)
        if (forms) o.put("elicitation", JSONObject().put("form", JSONObject()))
        val session = JSONObject()
        if (notices) session.put("notices", JSONObject())
        if (compaction) session.put("compaction", JSONObject())
        if (session.length() > 0) o.put("session", session)
        return o
    }
}

/**
 * 核心在 initialize 回答里声明的能力。
 *
 * [settingsVersion] 是 `agentCapabilities._meta.litemiyu.settings`：有它才能用设置扩展方法（docs/01-设置扩展方法.md）；
 * 没有的是 null。[usageVersion] 是 `_meta.litemiyu.usage`：核心在 `usage_update` 里带用量明细（[UsageMeta]）。
 */
data class AgentCapabilities(
    val loadSession: Boolean,
    val image: Boolean,
    val audio: Boolean,
    val embeddedContext: Boolean,
    val listSessions: Boolean,
    val resumeSession: Boolean,
    val closeSession: Boolean,
    val deleteSession: Boolean,
    val mcpHttp: Boolean,
    val mcpSse: Boolean,
    val settingsVersion: Int?,
    val usageVersion: Int? = null,
    /** `_meta.litemiyu.undo`：撤回一轮（`_litemiyu/session/undo`），回答和重放带轮号（docs/01「撤回一轮」）。 */
    val undoVersion: Int? = null,
    /** `_meta.litemiyu.preparing`：模型开始写工具调用时就报「准备……」那一步（docs/01「核心经 ACP 补报的几样」第一节）。 */
    val preparingVersion: Int? = null,
    /** `_meta.litemiyu.woke`：核心自己开的一轮有开始、结束的通知（同上第二节）。 */
    val wokeVersion: Int? = null,
    /** `_meta.litemiyu.retry`：重试的进度（同上第三节）。 */
    val retryVersion: Int? = null,
    /** `_meta.litemiyu.models`：模型这一层（`_litemiyu/models/add`、`update`、`remove`，列表里每个模型的五项资料；docs/01 第四节）。 */
    val modelsVersion: Int? = null,
    /** `_meta.litemiyu.rename`：会话改名（`_litemiyu/session/rename`；docs/01 第五节）。 */
    val renameVersion: Int? = null,
    /** `_meta.litemiyu.restore`：恢复撤回（`_litemiyu/session/restore`，docs/01 第九节）。 */
    val restoreVersion: Int? = null,
    /** `_meta.litemiyu.jobs`：后台命令和子代理的列表、通知、输出、停一个、全部停下（docs/01 第十一节）。 */
    val jobsVersion: Int? = null,
    /** `_meta.litemiyu.replayMarks`：载入旧会话时重放的回报带标记、补压缩和清空的那几行（docs/01 第十二、十三节）。 */
    val replayMarksVersion: Int? = null,
    /**
     * `_meta.litemiyu.linux`：核心照应用写的规格（`LITEMIYU_LINUX_SPEC`，docs/03 第八节）把命令放进 Linux 环境里跑。
     * 还没有核心带它；没有时设置里「在 Linux 环境里运行命令」照实写「需要新的核心」。
     */
    val linuxVersion: Int? = null,
    /** `_meta.litemiyu.agents`：子代理的细状态、切进去看它的对话（`_litemiyu/session/agents/view`，docs/01 第十五节）。 */
    val agentsVersion: Int? = null,
    /** `_meta.litemiyu.peers`：会话之间的消息（叫醒的起因 `session`、`idle`，列表上的 `mail`，发话那一步的 `peer`；docs/01 第十七节）。 */
    val peersVersion: Int? = null,
    /** `_meta.litemiyu.loop`：循环（`/loop`）和定时触发（`schedule_wakeup`），状态通知 `_litemiyu/session/loop`（docs/01 第二十节）。 */
    val loopVersion: Int? = null,
    /** `_meta.litemiyu.skills`：技能的列表和开关（`_litemiyu/skills/list`、`set`，docs/01 第二十一节）。 */
    val skillsVersion: Int? = null,
    /** `_meta.litemiyu.tools`：随应用带的工具的列表和开关（`_litemiyu/tools/list`、`set`，核心 AD-107，docs/01「随应用带的工具」）。 */
    val toolsVersion: Int? = null,
    /** `_meta.litemiyu.presets`：1 列预设、开会话时指定预设；2 另能在会话里换（docs/01 第二十五、二十六节）。 */
    val presetsVersion: Int? = null,
    /** `_meta.litemiyu.mcp`：MCP 服务的列表和开关（`_litemiyu/mcp/list`、`set`，docs/01 第二十七节）。 */
    val mcpVersion: Int? = null,
    /** `_meta.litemiyu.ignored`：`settings/list` 带被忽略的配置项（docs/01 第二十八节）。 */
    val ignoredVersion: Int? = null,
    /** 核心有哪些语言、这一次用哪种（[CoreLanguages]）；没有这一格（现在的核心）是 null。 */
    val languages: CoreLanguages? = null,
    /** 核心收图的上限（`_meta.litemiyu.picture`，主线 PX-1）；没有这一格的旧核心是 null（应用照 [PictureLimits.OLD_CORE] 办）。 */
    val picture: PictureLimits? = null,
    /** `_meta.litemiyu.history`：分段载入（session/load 带 `replay`、`_litemiyu/session/history`、`spoken`，docs/01 第三十六节）；没有的照旧整份重放。 */
    val historyVersion: Int? = null,
    /**
     * `_meta.litemiyu.cleared`：删一家供应商、一个模型时核心在同一次写里连带清掉指着它的默认模型和模型分级，回答带 `cleared`；没有默认模型时
     * 照样开会话、读会话（docs/01 第三十三、三十四节）。没有这一格的旧核心不替你清，应用自己清（[io.github.miyu_agent.litemiyu.engine.SettingsHub]）。
     */
    val clearedVersion: Int? = null,
) {
    companion object {
        fun parse(o: JSONObject?): AgentCapabilities {
            val c = o ?: JSONObject()
            val prompt = c.obj("promptCapabilities") ?: JSONObject()
            val sessions = c.obj("sessionCapabilities") ?: JSONObject()
            val mcp = c.obj("mcpCapabilities") ?: JSONObject()
            val lm = c.obj("_meta")?.obj("litemiyu")
            return AgentCapabilities(
                loadSession = c.bool("loadSession") == true,
                image = prompt.bool("image") == true,
                audio = prompt.bool("audio") == true,
                embeddedContext = prompt.bool("embeddedContext") == true,
                listSessions = sessions.present("list"),
                resumeSession = sessions.present("resume"),
                closeSession = sessions.present("close"),
                deleteSession = sessions.present("delete"),
                mcpHttp = mcp.bool("http") == true,
                mcpSse = mcp.bool("sse") == true,
                settingsVersion = lm?.int("settings"),
                usageVersion = lm?.int("usage"),
                undoVersion = lm?.int("undo"),
                preparingVersion = lm?.int("preparing"),
                wokeVersion = lm?.int("woke"),
                retryVersion = lm?.int("retry"),
                modelsVersion = lm?.int("models"),
                renameVersion = lm?.int("rename"),
                restoreVersion = lm?.int("restore"),
                jobsVersion = lm?.int("jobs"),
                replayMarksVersion = lm?.int("replayMarks"),
                linuxVersion = lm?.int("linux"),
                agentsVersion = lm?.int("agents"),
                peersVersion = lm?.int("peers"),
                loopVersion = lm?.int("loop"),
                skillsVersion = lm?.int("skills"),
                toolsVersion = lm?.int("tools"),
                presetsVersion = lm?.int("presets"),
                mcpVersion = lm?.int("mcp"),
                ignoredVersion = lm?.int("ignored"),
                languages = CoreLanguages.parse(lm),
                picture = PictureLimits.parse(lm?.obj("picture")),
                historyVersion = lm?.int("history"),
                clearedVersion = lm?.int("cleared"),
            )
        }
    }
}

/**
 * 核心收一张图的上限（握手 `_meta.litemiyu.picture = {"maxBytes", "maxSide"}`，docs/01「变基到主线 e487f6b」）：文件不超过 [maxBytes] 字节、
 * 宽和高都不超过 [maxSide] 像素。超过的核心整句不发（`attachment_too_big`），不再自己缩：应用附上图时自己缩到这里面（[io.github.miyu_agent.litemiyu.media.ImageCodec]）。
 */
data class PictureLimits(val maxBytes: Long, val maxSide: Int) {
    companion object {
        /**
         * 握手里没有这一格的核心（PX-1 以前的）照这两个数办：那几版核心自己缩，收原图的上限比这宽，应用缩到这里面一定收；
         * 刚起来、还没握过手时附上的图也照它（保守：之后握手给的上限只会是这么大或者更大时才不用再缩）。
         */
        val OLD_CORE = PictureLimits(5L * 1024 * 1024, 2000)

        /** `picture` 那一格；没有、两个数缺一个或者不是正数的交回 null。 */
        fun parse(p: JSONObject?): PictureLimits? {
            val bytes = p?.long("maxBytes") ?: return null
            val side = p.int("maxSide") ?: return null
            if (bytes <= 0 || side <= 0) return null
            return PictureLimits(bytes, side)
        }
    }
}

/**
 * 核心在握手里声明的语言（docs/04-多语言.md）：`_meta.litemiyu.languages` 是它有的语言（BCP-47 标签的列表），`language` 是这一次实际用的。
 * 这一格的确切形状核心那头还没定：先照「一个字符串的列表 + 一个字符串」接，形状定了只改 [parse] 这一处。没有 `languages` 的是 null
 * （现在的核心：当成只有英文和简体中文，[io.github.miyu_agent.litemiyu.platform.LanguageTable.CORE_DEFAULT]）。
 */
data class CoreLanguages(val languages: List<String>, val language: String?) {
    companion object {
        fun parse(lm: JSONObject?): CoreLanguages? {
            val list = lm?.arr("languages")?.strings()?.filter { it.isNotBlank() } ?: return null
            if (list.isEmpty()) return null
            return CoreLanguages(list, lm.str("language")?.takeIf { it.isNotBlank() })
        }
    }
}

/** initialize 的回答。[raw] 是原样的 result。 */
data class InitializeResult(
    val protocolVersion: Int,
    val agentCapabilities: AgentCapabilities,
    val agentInfo: Implementation?,
    val authMethods: List<JSONObject>,
    val raw: JSONObject,
) {
    companion object {
        fun parse(o: JSONObject): InitializeResult = InitializeResult(
            protocolVersion = need(o.int("protocolVersion"), "protocolVersion"),
            agentCapabilities = AgentCapabilities.parse(o.obj("agentCapabilities")),
            agentInfo = Implementation.parse(o.obj("agentInfo")),
            authMethods = o.arr("authMethods")?.objects().orEmpty(),
            raw = o,
        )
    }
}

/** session/list 里的一个会话。核心给编号、工作目录、最后有动静的时刻（RFC 3339 UTC），有标题或第一句话的给 [title]。 */
/** [mail] 是它收件目录里留着几封别的会话发来的话（`_meta.litemiyu.mail`，docs/01 第十七节第三条；醒着的会话当场收了，一般是 0）。 */
data class SessionInfo(val sessionId: String, val cwd: String, val title: String?, val updatedAt: String?, val mail: Int = 0) {
    companion object {
        fun parse(o: JSONObject): SessionInfo? {
            val id = o.str("sessionId") ?: return null
            val mail = o.obj("_meta")?.obj("litemiyu")?.int("mail") ?: 0
            return SessionInfo(id, o.str("cwd").orEmpty(), o.str("title"), o.str("updatedAt"), mail)
        }
    }
}

/** session/list 的回答。核心一页交完，[nextCursor] 总是 null。 */
data class SessionList(val sessions: List<SessionInfo>, val nextCursor: String?)

/**
 * session/new、load、resume 的回答：会话编号（新建的由核心起，载入、接上的就是请求里的那个）和整份配置项。[preset] 是开会话、载入会话的
 * 回答带的这个会话用的预设（`_meta.litemiyu.preset`，docs/01 第十四节）；接上（resume）的、旧的核心、应急模式没有。
 */
data class OpenedSession(val sessionId: String, val configOptions: List<ConfigOption>, val raw: JSONObject) {
    val preset: SessionPreset? get() = SessionPreset.of(raw)

    /** 带 `replay` 载入的回答里的游标（分段载入）；整份载入的是 null。 */
    val history: HistoryCursor? get() = HistoryCursor.of(raw)
}

/**
 * 会话用的预设：[id] 是编号（自带的 `full`、`bare`，自己定义的是配置里的名字）；[name] 是终端 `/status` 写的那个名字（核心照它的语言写好，
 * 配置里改了、删了的已经带上「（已修改）」「（已删除）」）；[state] 是 `same`、`changed`、`gone`。
 */
data class SessionPreset(val id: String, val name: String, val state: String) {
    companion object {
        fun of(result: JSONObject?): SessionPreset? = result?.obj("_meta")?.obj("litemiyu")?.obj("preset")?.let(::parse)

        /** `{"id", "name", "state"}` 那一格（开会话的回答、换预设的回答和通知里都是它）。 */
        fun parse(p: JSONObject): SessionPreset? {
            val id = p.str("id") ?: return null
            return SessionPreset(id, p.str("name")?.takeIf { it.isNotBlank() } ?: id, p.str("state") ?: "same")
        }
    }
}
