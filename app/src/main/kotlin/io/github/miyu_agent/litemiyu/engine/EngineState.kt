package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.acp.AvailableCommand
import io.github.miyu_agent.litemiyu.acp.ConfigOption
import io.github.miyu_agent.litemiyu.acp.Cost
import io.github.miyu_agent.litemiyu.acp.FormField
import io.github.miyu_agent.litemiyu.acp.SelectOption
import io.github.miyu_agent.litemiyu.acp.SessionUsage

/** 核心进程的状态。 */
sealed interface CoreStatus {
    data object Starting : CoreStatus

    /** 握过手了。[version] 是核心报的版本，[settings] 是核心带的设置扩展的版本（不带的是 null）。 */
    data class Ready(val name: String?, val version: String?, val settings: Int? = null) : CoreStatus

    /** 核心退出了（崩溃、被系统结束、管道断了）。[code] 是退出码（还不知道时是 null），[stderrTail] 是标准错误的最后几行。 */
    data class Exited(val code: Int?, val stderrTail: List<String>) : CoreStatus

    /** 起不来（找不到可执行文件、握手失败）。 */
    data class Failed(val reason: String) : CoreStatus
}

/** 当前会话开没开成。 */
sealed interface SessionStatus {
    data object Opening : SessionStatus
    data object Open : SessionStatus

    /** 没有能用的模型（核心开会话时回 -32603）。[detail] 是核心给人看的话。 */
    data class NoModel(val detail: String) : SessionStatus

    data class Failed(val message: String) : SessionStatus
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
    /** 有一轮在跑（发了话、核心还没回）。 */
    val running: Boolean = false,
    /** 载入会话时历史还在重放。 */
    val replaying: Boolean = false,
    val compacting: Boolean = false,
    val options: List<ConfigOption> = emptyList(),
    val usage: Usage? = null,
    /** 核心的会话累计（用量明细扩展；旧的核心没有，界面照 [usage] 显示能拿到的数）。 */
    val sessionUsage: SessionUsage? = null,
    /** 一次操作没成（换模型失败之类）给人看的一句；看过以后由界面调 [Engine.dismissError] 清掉。 */
    val error: String? = null,
    /** 核心报告的可用命令（available_commands_update）：输入框打「/」时列出来。 */
    val commands: List<AvailableCommand> = emptyList(),
) {
    val model: ConfigOption.Select?
        get() = options.firstOrNull { it.id == ConfigOption.MODEL } as? ConfigOption.Select
    val effort: ConfigOption.Select?
        get() = options.firstOrNull { it.id == ConfigOption.EFFORT } as? ConfigOption.Select

    /** 当前模型那一项（名字、供应商）。 */
    val modelOption: SelectOption?
        get() = model?.let { m -> m.options.firstOrNull { it.value == m.currentValue } }
}

/** 等人回答的确认和提问。[id] 是核心起的请求编号。 */
sealed interface Pending {
    val id: Any

    /**
     * 一步操作要人确认。[title] 是这一步要做什么，[command] 是完整的命令（有的话），[hazard] 是核心说的危险在哪，
     * [options] 是核心给的选项（文字用核心给的）。
     */
    data class Permission(
        override val id: Any,
        val title: String,
        val command: String?,
        val hazard: String?,
        val options: List<Choice>,
    ) : Pending

    /** 模型问人：[message] 是说明，[questions] 是题。 */
    data class Question(override val id: Any, val message: String, val questions: List<Ask>) : Pending

    data class Choice(val id: String, val name: String, val allow: Boolean)

    /**
     * 一道题。[field] 是表单的格子名（qN），[other] 是「自己写」那一格的名字（有选项的题才有），[choices] 是选项
     * （没有的是只能自己写的题），[multiple] 为真是多选。
     */
    data class Ask(
        val field: String,
        val title: String,
        val question: String,
        val choices: List<String>,
        val multiple: Boolean,
        val other: String?,
    ) {
        companion object {
            /** 核心的表单（qN、qN_other）拼回一道一道的题。 */
            fun fromForm(fields: List<FormField>): List<Ask> {
                val names = fields.map { it.name }.toSet()
                return fields.filter { !it.name.endsWith("_other") || (it.name.removeSuffix("_other") !in names) }
                    .map { f ->
                        val other = "${f.name}_other".takeIf { it in names }
                        Ask(
                            field = f.name,
                            title = f.title.orEmpty(),
                            question = f.description ?: f.title.orEmpty(),
                            choices = f.choices.orEmpty(),
                            multiple = f.type == "array",
                            other = other,
                        )
                    }
            }
        }
    }
}
