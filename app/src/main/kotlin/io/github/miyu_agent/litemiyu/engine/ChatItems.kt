package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.acp.TurnUsage
import io.github.miyu_agent.litemiyu.markdown.MdBlock

/**
 * 对话页消息列表里的一行。全是不可变的值，[key] 在会话里不重、不变：界面照它认同一行，没变的行（同一个实例）不重排。
 *
 * 一轮对话摊平成几行：用户的话、若干「时间线」（连着的思考和工具调用）和若干 Markdown 块（回答），最后是脚注。回答按块
 * 摊开（每块一行），流式时只有最后一块在变。
 */
sealed interface ChatItem {
    val key: String

    /**
     * 用户说的话。[images] 是一共带了几张图；[pictures] 是在本机的文件（界面发的话；载入的历史里核心重放的、文件还在的），
     * [inline] 是核心重放时带着数据的（应急模式贴的、没存成文件），[missing] 是文件已经不在了的张数；剩下的（旧的核心不重放图）
     * 界面画「不保留」的占位。[files] 是带的文件。
     */
    data class User(
        override val key: String,
        val text: String,
        val images: Int,
        val pictures: List<String> = emptyList(),
        val files: List<SentFile> = emptyList(),
        val inline: List<ToolPicture> = emptyList(),
        val missing: Int = 0,
        /** 核心给这一轮的轮号（撤回、编辑、重新生成用）；还没拿到（这一轮在跑）、核心没记下的、旧的核心是 null。 */
        val turn: Long? = null,
    ) : ChatItem {
        /** 既没有文件、也没有数据、也不是「已经不在了」的张数（旧的核心只说带过几张）。 */
        val unknown: Int get() = (images - pictures.size - inline.size - missing).coerceAtLeast(0)
    }

    /** 回答里的一块 Markdown。[live] 为真表示它是正在增长的那一块。 */
    data class Answer(override val key: String, val block: MdBlock, val live: Boolean) : ChatItem

    /**
     * 一段连着的思考、工具调用（界面上是一个圆角的容器）。[live] 为真表示这一段还在进行（最后一步可能还在长）；
     * [turnRunning] 为真表示它所在的那一轮还没结束（容器展开；结束以后自动收成一行，人自己展开、收起过的照人的）。
     */
    data class Steps(
        override val key: String,
        val steps: List<Step>,
        val live: Boolean,
        val turnRunning: Boolean = false,
    ) : ChatItem

    /**
     * 一轮下面的那一行。[endedAt] 是结束的时刻（墙上时间，毫秒；载入的历史里是 null），[elapsedMs] 是这一轮用了多久（载入的
     * 历史里没有）。[usage] 是核心写好的那一行（用量明细扩展，旧的核心没有）。[answer] 是这一轮回答的原文（「复制」用）。
     */
    data class Footer(
        override val key: String,
        val endedAt: Long?,
        val model: String?,
        val elapsedMs: Long?,
        val outcome: TurnOutcome,
        val usage: TurnUsage? = null,
        val answer: String = "",
    ) : ChatItem

    /**
     * 一行系统说明：核心发来的提示（没接上的 MCP 服务之类，[NoticeKind.PLAIN]），`/compact`、`/clear` 的结果和自动压缩的结果
     * （[SlashNotice]，docs/02 第十四节第 1 条）。[text] 是核心的原话（压缩失败的是原因）；压缩完了的带压缩前后的 token 数。
     */
    data class Notice(
        override val key: String,
        val text: String,
        val kind: NoticeKind = NoticeKind.PLAIN,
        val before: Long? = null,
        val after: Long? = null,
    ) : ChatItem {
        /** 「上下文已清空」：对话区把它顶到最上面（miyu-web `follow.js` 的 `toTop`）。 */
        val cleared: Boolean get() = kind == NoticeKind.CLEARED
    }

    /**
     * 核心自己开的一轮打头的那一行（后台命令做完、子代理交回报告……）：[lines] 是核心写好的终端那一行的字（一轮可能一起带上几条），
     * 界面照终端画成「● 后台命令完成 · 名字 · 用时」。[jobs] 是每一行说的是哪个任务（核心给的编号；点了开它的输出页，子代理切进去看），没有的是 null。
     * 载入旧会话时重放的回报画成同一个样子（docs/01 第十二节）；旧的核心重放的只有原文，[lines] 是空的，界面写「后台任务的回报」。
     */
    /** [jobs] 是每一行说的任务（点了开它的输出页），[sessions] 是别的会话发来的、空了的那几行说的会话（点了切过去）。 */
    data class Woke(
        override val key: String,
        val lines: List<String>,
        val jobs: List<String?> = emptyList(),
        val sessions: List<String?> = emptyList(),
        /** 到点交进来的那一行的全文（[WokeLines.fulls]）：有的那一行只画一行、点开看全文。 */
        val fulls: List<String?> = emptyList(),
    ) : ChatItem

    /** 提问答完以后留下的记录（[AskRecords]），夹在这一轮里、跟在 ask_user 那一步后面。 */
    data class Asked(override val key: String, val record: AskRecord) : ChatItem
}

/** 一轮是怎么结束的。 */
sealed interface TurnOutcome {
    data object Done : TurnOutcome
    data object Cancelled : TurnOutcome

    /** 工具调用的次数到了上限。 */
    data object StepLimit : TurnOutcome

    /** 出错：[message] 是核心给人看的话，[errorClass] 是核心的分类（`data.class`，如 rate_limited）。 */
    data class Failed(val message: String, val errorClass: String?) : TurnOutcome

    /** 核心在这一轮里退出了。 */
    data object CoreExited : TurnOutcome
}

/** 时间线里的一步：一段思考或者一个工具调用。 */
data class Step(
    val id: String,
    val kind: StepKind,
    /** 工具名（shell、view、apply_patch，旧会话里的 read、write、edit、ask_user……）；思考是 null。 */
    val tool: String?,
    /** 核心起的标题（「Run ls」「Read a.txt」）。 */
    val title: String,
    /** 命令本身（shell 的 `command`）。 */
    val command: String?,
    /** 模型给命令写的短标题（shell 的 `description`）。 */
    val description: String?,
    /** 读、写、改的文件（绝对路径）。 */
    val path: String?,
    val status: StepStatus,
    /** 思考的字；工具的输出（核心给的文字结果）。 */
    val text: String,
    /** 写、改文件的差异。 */
    val diffs: List<FileDiff>,
    /** 被核心拦下没有执行的原因（去掉了 "Not run: " 的那一句）。 */
    val refusal: String?,
    val startedAt: Long,
    val endedAt: Long?,
    /** 次要的信息取的那一格参数（照终端每个工具的 `subject`，[StepLines.argOf]）：查历史的 query、子代理的 description…… */
    val arg: String? = null,
    /** 工具结果里的图片（ACP 的图片内容块）。核心 42127e6 不发（读图片只给路径），别的核心、以后的核心可能发。 */
    val pictures: List<ToolPicture> = emptyList(),
    /**
     * [startedAt]、[endedAt] 是真的用时（界面发起的轮）。载入的历史是 false：核心重放不带每一步的用时，重放到达的时刻算出来的
     * 「1 ms」「0.0s」是假的，界面不写用时。
     */
    val timed: Boolean = true,
    /** ask_user 问的题（那一步的参数）：抽屉补选项的说明、答完以后的记录照它（[AskRecords]）。别的工具是 null。 */
    val asked: List<AskedQuestion>? = null,
    /**
     * 模型还在写这一步的参数（核心的「准备……」，`_meta.litemiyu.preparing`）：时间线上写「准备写入」，写完原地变成正式的那一步。
     */
    val preparing: Boolean = false,
    /** 放到后台的命令（`run_in_background`）、派子代理：点了开它派出的那个任务的输出页、子代理切进去看（docs/02 第十六节）。 */
    val background: Boolean = false,
    /** 发话的那一步（`send_message`）发给了谁（核心 AD-54 起的 `_meta.litemiyu.peer`，做完那一条才带）：点了切过去（docs/02 第二十二节）。 */
    val peer: StepPeer? = null,
    /**
     * 这一步（`shell`）里经命令调的工具（`"$LITEMIYU_BIN" tool <名>`）：核心另报的卡片，编号是这一步的编号加 `.i<n>`（[Steps.outerOf]），
     * 照到达的先后（同终端 `transcript/inner.rs` 记在外层那一步下面）。画法见 [InnerLook]。
     */
    val inner: List<Step> = emptyList(),
)

/** 发给了别的会话 [session]（短编号 [short]、名字 [title]），或者自己派的子代理 [job]，或者派它的会话（[parent]，子代理才会这样发）。 */
data class StepPeer(val session: String?, val short: String?, val title: String?, val job: String?, val parent: Boolean)

/** 工具结果里的一张图：[data] 是 base64。 */
data class ToolPicture(val data: String, val mimeType: String) {
    override fun toString(): String = "ToolPicture($mimeType, base64 ${data.length} chars)"
}

enum class StepKind { THOUGHT, COMMAND, EDIT, READ, OTHER }

enum class StepStatus { PENDING, RUNNING, DONE, FAILED, REFUSED }

/**
 * 一个文件的改动。[added]、[removed] 是加、删的行数。[created]：核心说原来没有这个文件（对比的 `oldText` 是 null：补丁新建的文件，
 * 旧会话里的写入）。
 */
data class FileDiff(val path: String, val lines: List<DiffLine>, val added: Int, val removed: Int, val created: Boolean = false) {
    /** 这一步新建了这个文件：补丁新建的（[created]），旧会话里的写入没有删的行（原来的认法）。 */
    fun isNewFile(step: Step): Boolean = created || (step.tool == "write" && removed == 0)
}

data class DiffLine(val kind: DiffKind, val text: String)

enum class DiffKind { ADDED, REMOVED, SAME }

/**
 * 一行系统说明是哪一种（画法照终端 `transcript/compaction.rs` 和 miyu-web `compactedNote`）：[PLAIN] 核心的提示（黄字）；[INFO] 没有执行的
 * （「没有执行：……」，暗字）；[CLEARED]、[COMPACTED] 绿点那一行（字照终端 `compaction.cleared`、`compaction.done`）；[FAILED] 压缩、清空没成
 * （红字，核心的原话）；[COMPACT_FAILED] 自动压缩没成（红字，「压缩失败：原因」）。
 */
enum class NoticeKind { PLAIN, INFO, CLEARED, COMPACTED, FAILED, COMPACT_FAILED }
