package io.github.miyu_agent.litemiyu.acp

import org.json.JSONObject

/**
 * `session/update` 通知里的一条更新（`params.update`），照 `sessionUpdate` 一格分种类。每种都留着原样的 [raw]。
 *
 * 核心实际会发的九种（读 litemiyu2 `cli/acp/` 的代码列出来的）：[AgentMessageChunk]、[AgentThoughtChunk]、
 * [UserMessageChunk]（只在载入会话的重放里）、[ToolCall]、[ToolCallUpdate]、[AvailableCommandsUpdate]、[UsageUpdate]、
 * [CompactionUpdate]（应用声明了才发）、[Notice]（应用声明了才发）。
 *
 * 规范里有、核心现在不发、这里也做了类型的：[Plan]、[ConfigOptionUpdate]。
 * 别的种类，和认得种类但缺了必需格子的，都读成 [Unknown]（带原样的 JSON 和读不懂的原因），交给上层，不丢、不崩。
 */
sealed interface SessionUpdate {
    val raw: JSONObject

    /** 回答的一段字。 */
    data class AgentMessageChunk(val content: ContentBlock, val messageId: String?, override val raw: JSONObject) :
        SessionUpdate

    /** 思考的一段字。 */
    data class AgentThoughtChunk(val content: ContentBlock, val messageId: String?, override val raw: JSONObject) :
        SessionUpdate

    /** 用户说过的话。核心只在 session/load 重放历史时发（平常那一句是应用自己发的）。 */
    data class UserMessageChunk(val content: ContentBlock, val messageId: String?, override val raw: JSONObject) :
        SessionUpdate

    /**
     * 一个工具调用开始了。核心的编号是 `<日志行>/<模型起的编号>`（子代理要的确认是 `agent/<编号>`），在会话里不重。
     * [name] 是工具名（shell、read、write、edit……），[rawInput] 是模型写的参数原样。
     */
    data class ToolCall(
        val toolCallId: String,
        val title: String,
        val name: String?,
        val kind: ToolKind?,
        val status: ToolCallStatus?,
        val content: List<ToolCallContent>,
        val locations: List<ToolCallLocation>,
        val rawInput: Any?,
        val rawOutput: Any?,
        override val raw: JSONObject,
    ) : SessionUpdate

    /** 一个工具调用变了。没给的格子是 null（不是空列表）：照规范，只有给了的才换掉。 */
    data class ToolCallUpdate(
        val toolCallId: String,
        val title: String?,
        val name: String?,
        val kind: ToolKind?,
        val status: ToolCallStatus?,
        val content: List<ToolCallContent>?,
        val locations: List<ToolCallLocation>?,
        val rawInput: Any?,
        val rawOutput: Any?,
        override val raw: JSONObject,
    ) : SessionUpdate

    /** 斜杠命令的列表变了。核心在开会话的回答之后发：compact（带输入提示）、clear。 */
    data class AvailableCommandsUpdate(val commands: List<AvailableCommand>, override val raw: JSONObject) :
        SessionUpdate

    /**
     * 上下文用了多少、窗口多大（单位是 token），花了多少钱。核心在 session/prompt 的回答之后才发，和上次一样的不发。
     * [meta] 是核心的用量明细扩展（[UsageMeta]），旧的核心没有。
     */
    data class UsageUpdate(
        val used: Long,
        val size: Long,
        val cost: Cost?,
        override val raw: JSONObject,
        val meta: UsageMeta? = null,
    ) : SessionUpdate

    /** 一次压缩开始、结束。同一个 [compactionId] 先 in_progress，再是一个结束的状态。 */
    data class CompactionUpdate(
        val compactionId: String,
        val status: CompactionStatus,
        val error: String?,
        override val raw: JSONObject,
    ) : SessionUpdate

    /** 给人看的一条提示，不是会话历史（核心报编辑器带来的 MCP 服务没接上）。 */
    data class Notice(
        val severity: NoticeSeverity,
        val title: String,
        val description: String?,
        override val raw: JSONObject,
    ) : SessionUpdate

    /** 规范的执行计划（核心不发）。 */
    data class Plan(val entries: List<PlanEntry>, override val raw: JSONObject) : SessionUpdate

    /** 规范的配置项变了（核心不发：换模型的结果在 session/set_config_option 的回答里）。 */
    data class ConfigOptionUpdate(val configOptions: List<ConfigOption>, override val raw: JSONObject) : SessionUpdate

    /**
     * 规范的会话信息变了（核心 AD-40 起改名以后发）。[title] 是新的标题；[titleCleared] 为真是标题去掉了（`title` 是 null，
     * session/list 里回到照第一句话写）。没带 `title` 这一格的两样都不是。
     */
    data class SessionInfoUpdate(val title: String?, val updatedAt: String?, override val raw: JSONObject) :
        SessionUpdate {
        val titleCleared: Boolean get() = raw.has("title") && raw.isNull("title")
    }

    /** 不认识的种类，或者认得种类但读不懂（[problem] 说缺了什么）。 */
    data class Unknown(val kind: String?, val problem: String?, override val raw: JSONObject) : SessionUpdate

    companion object {
        /** 读一条更新（`params.update` 那个对象）。不会抛异常。 */
        fun parse(o: JSONObject): SessionUpdate {
            val kind = o.str("sessionUpdate")
            return try {
                parseKnown(kind, o) ?: Unknown(kind, null, o)
            } catch (e: Malformed) {
                Unknown(kind, e.message, o)
            }
        }

        private fun parseKnown(kind: String?, o: JSONObject): SessionUpdate? = when (kind) {
            "agent_message_chunk" -> AgentMessageChunk(chunk(o), o.str("messageId"), o)
            "agent_thought_chunk" -> AgentThoughtChunk(chunk(o), o.str("messageId"), o)
            "user_message_chunk" -> UserMessageChunk(chunk(o), o.str("messageId"), o)
            "tool_call" -> ToolCall(
                toolCallId = need(o.str("toolCallId"), "toolCallId"),
                title = need(o.str("title"), "title"),
                name = o.str("name"),
                kind = o.str("kind")?.let(::ToolKind),
                status = o.str("status")?.let(::ToolCallStatus),
                content = parseToolContent(o).orEmpty(),
                locations = parseLocations(o).orEmpty(),
                rawInput = o.raw("rawInput"),
                rawOutput = o.raw("rawOutput"),
                raw = o,
            )
            "tool_call_update" -> parseToolCallUpdate(o)
            "available_commands_update" -> AvailableCommandsUpdate(
                need(o.arr("availableCommands"), "availableCommands").objects().mapNotNull(AvailableCommand::parse),
                o,
            )
            "usage_update" -> UsageUpdate(
                need(o.long("used"), "used"),
                need(o.long("size"), "size"),
                o.obj("cost")?.let(Cost::parse),
                o,
                UsageMeta.parse(o),
            )
            "compaction_update" -> CompactionUpdate(
                need(o.str("compactionId"), "compactionId"),
                CompactionStatus(need(o.str("status"), "status")),
                o.str("error"),
                o,
            )
            "notice" -> Notice(
                NoticeSeverity(need(o.str("severity"), "severity")),
                need(o.str("title"), "title"),
                o.str("description"),
                o,
            )
            "plan" -> Plan(need(o.arr("entries"), "entries").objects().mapNotNull(PlanEntry::parse), o)
            "config_option_update" -> ConfigOptionUpdate(
                ConfigOption.parseList(need(o.arr("configOptions"), "configOptions")),
                o,
            )
            "session_info_update" -> SessionInfoUpdate(o.str("title"), o.str("updatedAt"), o)
            else -> null
        }

        private fun chunk(o: JSONObject): ContentBlock = ContentBlock.parse(need(o.obj("content"), "content"))
    }
}

/** 读 `tool_call_update`，也用来读权限确认里的 `toolCall`（规范里两处是同一个形状）。 */
internal fun parseToolCallUpdate(o: JSONObject): SessionUpdate.ToolCallUpdate = SessionUpdate.ToolCallUpdate(
    toolCallId = need(o.str("toolCallId"), "toolCallId"),
    title = o.str("title"),
    name = o.str("name"),
    kind = o.str("kind")?.let(::ToolKind),
    status = o.str("status")?.let(::ToolCallStatus),
    content = parseToolContent(o),
    locations = parseLocations(o),
    rawInput = o.raw("rawInput"),
    rawOutput = o.raw("rawOutput"),
    raw = o,
)

/** 一条斜杠命令。[inputHint] 有的表示命令后面可以跟一段字（核心的 compact 有，clear 没有）。 */
data class AvailableCommand(val name: String, val description: String, val inputHint: String?) {
    companion object {
        fun parse(o: JSONObject): AvailableCommand? {
            val name = o.str("name") ?: return null
            return AvailableCommand(name, o.str("description").orEmpty(), o.obj("input")?.str("hint"))
        }
    }
}

/** 花了多少钱。 */
data class Cost(val amount: Double, val currency: String) {
    companion object {
        fun parse(o: JSONObject): Cost? {
            val amount = o.double("amount") ?: return null
            return Cost(amount, o.str("currency") ?: "USD")
        }
    }
}

/** 执行计划的一项（规范；核心不发）。 */
data class PlanEntry(val content: String, val priority: String?, val status: String?) {
    companion object {
        fun parse(o: JSONObject): PlanEntry? =
            o.str("content")?.let { PlanEntry(it, o.str("priority"), o.str("status")) }
    }
}

/** 读到的消息缺了必需的格子。 */
internal class Malformed(message: String) : Exception(message)

internal fun <T> need(value: T?, field: String): T = value ?: throw Malformed("missing or wrong type: $field")
