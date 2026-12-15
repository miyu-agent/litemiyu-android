package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.acp.AvailableCommand
import io.github.miyu_agent.litemiyu.acp.SessionPreset
import io.github.miyu_agent.litemiyu.acp.ConfigOption
import io.github.miyu_agent.litemiyu.acp.Cost
import io.github.miyu_agent.litemiyu.acp.SelectOption
import io.github.miyu_agent.litemiyu.acp.SessionUsage

/** 核心进程的状态。 */
sealed interface CoreStatus {
    data object Starting : CoreStatus

    /**
     * 握过手了。[version] 是核心报的版本，[settings] 是核心带的设置扩展的版本（不带的是 null），[undo]：核心能撤回一轮
     * （`_meta.litemiyu.undo`，「重新生成」「编辑」「撤回上一轮」看它）。
     */
    data class Ready(
        val name: String?,
        val version: String?,
        val settings: Int? = null,
        val undo: Boolean = false,
        /** 核心能给会话改名（`_meta.litemiyu.rename`，docs/01 第五节）：会话菜单、「这个会话」里的「重命名」看它。 */
        val rename: Boolean = false,
        /** 核心能恢复撤回（`_meta.litemiyu.restore`，docs/01 第九节）：撤回以后那一行「恢复」看它。 */
        val restore: Boolean = false,
        /** 核心报后台命令和子代理（`_meta.litemiyu.jobs`，docs/01 第十一节）：状态行的入口、面板、「全部停止」看它。 */
        val jobs: Boolean = false,
        /** 核心照应用的规格把命令放进 Linux 环境里跑（`_meta.litemiyu.linux`，docs/03 第八节）：设置「Linux 环境」页看它。 */
        val linux: Boolean = false,
        /** 核心能列技能、开关技能（`_meta.litemiyu.skills`，docs/01 第二十一节）：设置里「技能」那一页看它。 */
        val skills: Boolean = false,
        /** 核心能列、开关随应用带的工具（`_meta.litemiyu.tools`，核心 AD-107）：设置里「工具」那一页看它。 */
        val tools: Boolean = false,
        /** 预设的能力号（`_meta.litemiyu.presets`，docs/01 第二十五、二十六节；旧的核心 0）：1 起设置里「预设」那一页、`/new <预设名>`，2 起会话里换。 */
        val presets: Int = 0,
        /** 核心能列、开关 MCP 服务（`_meta.litemiyu.mcp`，docs/01 第二十七节）：设置里「MCP」那一页看它。 */
        val mcp: Boolean = false,
        /** `settings/list` 带被忽略的配置项（`_meta.litemiyu.ignored`，docs/01 第二十八节）：设置首页最下面那几行看它。 */
        val ignored: Boolean = false,
        /** 核心声明的语言和这一次用的（docs/04-多语言.md）；没声明是 null：界面语言照它挑（[io.github.miyu_agent.litemiyu.platform.LanguageSync]）。 */
        val languages: io.github.miyu_agent.litemiyu.acp.CoreLanguages? = null,
        /** 核心收图的上限（`_meta.litemiyu.picture`）；旧核心没有是 null：附上的图照 [pictureLimits] 缩。 */
        val picture: io.github.miyu_agent.litemiyu.acp.PictureLimits? = null,
        /** 核心能分段载入（`_meta.litemiyu.history`）：跳转消息照核心列的你说过的话（`spoken`），没载入的那一句先取到再跳。 */
        val history: Boolean = false,
    ) : CoreStatus

    /** 核心退出了（崩溃、被系统结束、管道断了）。[code] 是退出码（还不知道时是 null），[stderrTail] 是标准错误的最后几行。 */
    data class Exited(val code: Int?, val stderrTail: List<String>) : CoreStatus

    /** 起不来（找不到可执行文件、握手失败）。 */
    data class Failed(val reason: String) : CoreStatus
}

/** 附上的图要缩到的上限：握过手的照核心给的，没握手、旧核心照 [io.github.miyu_agent.litemiyu.acp.PictureLimits.OLD_CORE]。 */
fun CoreStatus.pictureLimits(): io.github.miyu_agent.litemiyu.acp.PictureLimits =
    (this as? CoreStatus.Ready)?.picture ?: io.github.miyu_agent.litemiyu.acp.PictureLimits.OLD_CORE

/** 当前会话开没开成。 */
sealed interface SessionStatus {
    data object Opening : SessionStatus
    data object Open : SessionStatus

    /** 没有能用的模型（核心开会话时回 -32603）。[detail] 是核心给人看的话。 */
    data class NoModel(val detail: String) : SessionStatus

    data class Failed(val message: String) : SessionStatus

    /**
     * 载入不成（session/load 回了错）：留在这个会话上，写核心的话 [detail]（照终端 `app/unread.rs`）。[retryAt] 不是 null：
     * 一时读不了，到这个时刻（墙上时间，毫秒）自动再试；是 null：不再自动试（试够了，或者核心说没有这个会话），人可以点「重试」。
     * [missing]：核心说没有这个会话。
     */
    data class LoadFailed(val detail: String, val retryAt: Long?, val missing: Boolean = false) : SessionStatus
}

/** 上下文用了多少、窗口多大（token），花了多少钱。 */
data class Usage(val used: Long, val size: Long, val cost: Cost?)

/**
 * 当前打开的会话：页面只读这一份。[items] 每次都是新的列表，但没变的行是同一个实例。
 */
data class OpenSession(
    val status: SessionStatus = SessionStatus.Opening,
    val sessionId: String? = null,
    val title: String? = null,
    val cwd: String = "",
    val items: List<ChatItem> = emptyList(),
    /**
     * 这个会话里开过一轮（说过话、核心自己开过一轮）：撤光了以后正文是空的，会话照终端留着（日志在、能恢复、标题照旧），离开时不当成空会话删掉，
     * 也不能换工作目录（[untouched]）。
     */
    val spoke: Boolean = false,
    /** 有一轮在跑（发了话、核心还没回）。 */
    val running: Boolean = false,
    /** 这一轮开始的时刻（墙上时间，毫秒）：运行状态行的用时照它数，切走再切回来不从 0 数。 */
    val turnStartedAt: Long? = null,
    /** 载入会话时历史还在重放。 */
    val replaying: Boolean = false,
    /** 在压缩上下文（`compaction_update` 的 `in_progress` 到结束；`/compact` 的到结果那一段到了为止）。 */
    val compacting: Compacting? = null,
    val options: List<ConfigOption> = emptyList(),
    /** 这个会话用的预设（开会话、载入会话的回答带的，docs/01 第十四节）：「这个会话」面板写；核心没给的是 null，不写这一项。 */
    val preset: SessionPreset? = null,
    val usage: Usage? = null,
    /** 核心的会话累计（用量明细扩展；旧的核心没有，界面照 [usage] 显示能拿到的数）。 */
    val sessionUsage: SessionUsage? = null,
    /** 一次操作没成（换模型失败之类）给人看的一句；看过以后由界面调 [Engine.dismissError] 清掉。 */
    val error: String? = null,
    /** 核心报告的可用命令（available_commands_update）：输入框打「/」时列出来。 */
    val commands: List<AvailableCommand> = emptyList(),
    /** 核心在重试这一轮的请求（`_litemiyu/session/retry`）：运行状态行写出来；又出字了、这一轮结束了就是 null。 */
    val retry: RetryState? = null,
    /**
     * 在撤回（「重新生成」「编辑」「撤回上一轮」、刚发就打断）：完了以前发的话排着，
     * 两排按钮藏起来。
     */
    val reverting: Boolean = false,
    /** 正在编辑你说过的一句（终端 `/edit`，docs/02 第十四节第 2 条）：发送时才撤回。 */
    val editing: Editing? = null,
    /** 刚撤回、还能恢复（终端 `/restore` 的条件，docs/01 第九节）：正文底下「已撤回 · 恢复」那一行；开了新的一轮就是 null。 */
    val restorable: Restorable? = null,
    /**
     * 这一份是切进去看的子代理的对话（docs/01 第十五节，docs/02 第二十一节），不是一个会话：只读，[sessionId] 是子会话的编号（各有各的
     * 跟随器、滚到哪），[AgentPeek.parent] 是派它的会话（抽屉上标着它、回去回到它）。
     */
    val agent: AgentPeek? = null,
    /** 这个会话现在的循环或者定时触发（`_litemiyu/session/loop`，docs/01 第二十节）；没有的是 null。核心退出时跟着没了。 */
    val loop: io.github.miyu_agent.litemiyu.acp.LoopState? = null,
    /** 核心给人看的提示（`_litemiyu/session/notice`，docs/01 第二十三节），还没点掉的：输入框上面一条一条。 */
    val notices: List<io.github.miyu_agent.litemiyu.acp.CoreNotice> = emptyList(),
    /** 分段载入的会话往上还能取（[Older]，docs/02 第三十一节）；整份载入的、新会话是 null。 */
    val older: Older? = null,
    /** 这个会话离开时放掉过几次手里的行（[Engine.trimAway]）：变了的话页面从最底下重新看起（列表位置换一份新的）。 */
    val trims: Int = 0,
) {
    /**
     * 一句话都没说过的会话（[empty] 是消息列表空不空；没开过一轮、没有标题）：换工作目录（其实是在别的目录开一个新的）、离开时当空会话删掉、
     * 默认目录变了换成新的，都只对它。一处判断，界面、Engine 都读这里（h48 记的：撤光以后界面照「列表空」又让换目录）。
     */
    fun untouched(empty: Boolean): Boolean = empty && !spoke && title == null

    val model: ConfigOption.Select?
        get() = options.firstOrNull { it.id == ConfigOption.MODEL } as? ConfigOption.Select
    val effort: ConfigOption.Select?
        get() = options.firstOrNull { it.id == ConfigOption.EFFORT } as? ConfigOption.Select

    /** 当前模型那一项（名字、供应商）。 */
    val modelOption: SelectOption?
        get() = model?.let { m -> m.options.firstOrNull { it.value == m.currentValue } }
}

/**
 * 正在编辑 [key] 那一句（核心的轮号 [turn]）。[beforeText]、[beforeFiles] 是开始编辑以前输入框里没发的字和附件：取消、发出去以后放回去。
 */
data class Editing(val key: String, val turn: Long, val beforeText: String, val beforeFiles: List<Attachment>)

/**
 * 撤回以后还能恢复：[jobs] 一起停了几个后台任务，[compactions]、[clears] 一起撤了几次压缩、清空（终端撤回那一行的说明）；[putBack] 是放回
 * 输入框的那句话（恢复时框里还是这句、没动过的，一并收回，miyu-web `/restore`）。
 */
data class Restorable(val jobs: Int = 0, val compactions: Int = 0, val clears: Int = 0, val putBack: String = "")

/** 一次压缩：[manual] 是 `/compact`（画进度那一行），别的是自动压缩（绿点「正在压缩上下文…」）。 */
data class Compacting(val manual: Boolean)

/**
 * 在等着重试：第 [attempt] 次、这一类错最多 [limit] 次，[message] 是出错的原话（终端那一句去掉「重试 3/8：」），[due] 是到点重试的时刻
 * （墙上时间，毫秒），[line] 是核心写好的终端那一句。
 */
data class RetryState(val attempt: Int, val limit: Int, val message: String, val due: Long, val line: String)

/** 等人回答的提问。[id] 是核心起的请求编号。（核心 2026-12-05 起不再问人确认，确认的那一种去掉了。） */
sealed interface Pending {
    val id: Any

    /** 哪个会话的（核心的请求里带的；提问可能不带，见 [Engine] 怎么归）。 */
    val sessionId: String?

    /** 模型问人：[message] 是说明，[questions] 是题，[toolCallId] 是 ask_user 那一步的编号。 */
    data class Question(
        override val id: Any,
        val message: String,
        val questions: List<AskQuestion>,
        val toolCallId: String? = null,
        override val sessionId: String? = null,
    ) : Pending
}

/**
 * 正在看的子代理：派它的会话 [parent]、任务编号 [job]、名字 [title]、核心给的那一句 [tag]（「子代理 · 名字」）。
 * [talkable]：能往里说话（核心 `agents` ≥ 2、列表里它 `talkable`，没被核心拒过；docs/01 第三十节），这一页放输入框，不然只读；
 * [queued]：它这一轮在跑时你说的、核心排着还没带上的几句（输入框上面「排着的话」那几行）。
 */
data class AgentPeek(
    val parent: String,
    val job: String,
    val title: String,
    val tag: String,
    val fork: Boolean,
    val talkable: Boolean = false,
    val queued: List<Queued> = emptyList(),
)

/**
 * 分段载入的会话列表顶上那一行（docs/02 第三十一节）：[more] 更早的还有（往上翻快到头时取，[Engine.loadOlder]），[loading] 正在取，
 * [failed] 上一次取不成的原因（核心的原话；往上拉、点一下再取）。
 */
data class Older(val more: Boolean, val loading: Boolean, val failed: String?)
