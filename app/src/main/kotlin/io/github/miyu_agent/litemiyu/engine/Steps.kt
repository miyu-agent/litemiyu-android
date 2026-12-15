package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.acp.ContentBlock
import io.github.miyu_agent.litemiyu.acp.SessionUpdate
import io.github.miyu_agent.litemiyu.acp.ToolCallContent
import io.github.miyu_agent.litemiyu.acp.ToolCallStatus
import io.github.miyu_agent.litemiyu.acp.ToolKind
import org.json.JSONObject

/** 把核心的 tool_call、tool_call_update 做成、并进 [Step]。 */
object Steps {
    /** 核心拦下高危命令时交回的那一句的开头（lm2-core `tools/guard.rs`）。 */
    private const val NOT_RUN = "Not run: "

    /** 模型问人的工具。 */
    const val ASK_USER = "ask_user"

    private val INNER = Regex("^(.+)\\.i\\d+$")

    /**
     * 经命令调的工具的卡片挂在哪一步下面：编号 `<外层的编号>.i<n>`（核心 `cli/acp/wire.rs`，例 `1/call_1.i3`）交回外层的编号；别的是 null。
     * 只是照写法认，外层那一步在不在手里由 [Transcript] 看。
     */
    fun outerOf(id: String): String? = INNER.matchEntire(id)?.groupValues?.get(1)

    fun fromCall(c: SessionUpdate.ToolCall, now: Long): Step {
        val input = c.rawInput as? JSONObject
        val status = status(c.status) ?: StepStatus.RUNNING
        val text = texts(c.content)
        return refine(
            Step(
                id = c.toolCallId,
                kind = kindOf(c.name, c.kind),
                tool = c.name,
                title = c.title,
                command = input?.optStringOrNull("command"),
                description = input?.optStringOrNull("description"),
                path = c.locations.firstOrNull()?.path ?: input?.optStringOrNull("file_path"),
                status = status,
                text = text.orEmpty(),
                diffs = diffs(c.content),
                refusal = null,
                startedAt = now,
                endedAt = if (status.ended()) now else null,
                arg = argOf(c.name, input),
                pictures = pictures(c.content),
                asked = askedOf(c.name, input),
                preparing = preparingOf(c.raw) == true,
                background = backgroundOf(c.name, input),
            ),
        )
    }

    /** 放到后台的命令（`shell` 带 `run_in_background`）、派子代理（`subagent`）。 */
    private fun backgroundOf(tool: String?, input: JSONObject?): Boolean = when (tool) {
        "subagent", "agent" -> true
        "shell" -> input?.optBoolean("run_in_background") == true
        else -> false
    }

    /** `_meta.litemiyu.preparing`（docs/01「核心经 ACP 补报的几样」第一节）；没带的是 null。 */
    private fun preparingOf(raw: JSONObject): Boolean? = lm(raw)?.opt("preparing") as? Boolean

    private fun lm(raw: JSONObject): JSONObject? = (raw.opt("_meta") as? JSONObject)?.opt("litemiyu") as? JSONObject

    /** 准备了、没有变成正式一步的（`_meta.litemiyu.discarded`）。 */
    fun discarded(u: SessionUpdate.ToolCallUpdate): Boolean = lm(u.raw)?.opt("discarded") == true

    private fun argOf(tool: String?, input: JSONObject?): String? =
        StepLines.argOf(tool)?.let { input?.optStringOrNull(it) }

    private fun askedOf(tool: String?, input: JSONObject?): List<AskedQuestion>? =
        if (tool == ASK_USER) AskQuestions.fromRawInput(input) else null

    /** 同一个编号又来一次 tool_call（先报了 pending 的精简版，后来又报全的）：给了的格子换掉。 */
    fun mergeCall(old: Step, new: Step): Step = refine(
        old.copy(
            kind = if (new.tool != null) new.kind else old.kind,
            tool = new.tool ?: old.tool,
            title = new.title.ifEmpty { old.title },
            command = new.command ?: old.command,
            description = new.description ?: old.description,
            path = new.path ?: old.path,
            status = new.status,
            text = new.text.ifEmpty { old.text },
            diffs = new.diffs.ifEmpty { old.diffs },
            endedAt = new.endedAt ?: old.endedAt,
            arg = new.arg ?: old.arg,
            pictures = new.pictures.ifEmpty { old.pictures },
            asked = new.asked ?: old.asked,
            preparing = new.preparing,
            background = new.background || old.background,
        ),
    )

    /** tool_call_update：照规范只换给了的格子。 */
    fun apply(old: Step, u: SessionUpdate.ToolCallUpdate, now: Long): Step {
        val input = u.rawInput as? JSONObject
        val status = status(u.status) ?: old.status
        val text = u.content?.let(::texts)
        val diffs = u.content?.let(::diffs)
        val preparing = preparingOf(u.raw) ?: old.preparing
        // 准备完了、开始跑：用时从这一刻算（准备用了多久那一行自己写过了）
        val started = if (old.preparing && !preparing) now else old.startedAt
        return refine(
            old.copy(
                kind = if (u.name != null || u.kind != null) kindOf(u.name ?: old.tool, u.kind) else old.kind,
                tool = u.name ?: old.tool,
                title = u.title ?: old.title,
                command = input?.optStringOrNull("command") ?: old.command,
                description = input?.optStringOrNull("description") ?: old.description,
                path = u.locations?.firstOrNull()?.path ?: old.path ?: input?.optStringOrNull("file_path"),
                status = status,
                text = text ?: old.text,
                diffs = if (diffs.isNullOrEmpty()) old.diffs else diffs,
                endedAt = if (status.ended()) old.endedAt ?: now else null,
                arg = argOf(u.name ?: old.tool, input) ?: old.arg,
                pictures = u.content?.let(::pictures)?.takeIf { it.isNotEmpty() } ?: old.pictures,
                asked = askedOf(u.name ?: old.tool, input) ?: old.asked,
                preparing = preparing,
                startedAt = started,
                background = old.background || backgroundOf(u.name ?: old.tool, input),
                peer = peerOf(u.raw) ?: old.peer,
            ),
        )
    }

    /** `_meta.litemiyu.peer`（发话那一步做完时带）：没有的、认不出的（核心不带）是 null。 */
    fun peerOf(raw: JSONObject?): StepPeer? {
        val p = raw?.optJSONObject("_meta")?.optJSONObject("litemiyu")?.optJSONObject("peer") ?: return null
        if (p.optBoolean("parent")) return StepPeer(null, null, null, null, parent = true)
        val session = p.optStringOrNull("session")
        return StepPeer(session, p.optStringOrNull("short"), p.optStringOrNull("title")?.ifBlank { null }, p.optStringOrNull("job"), parent = false)
            .takeIf { session != null || it.job != null }
    }

    /** 重放时只有 update、没有发起的那一条：照 update 做一步。 */
    fun fromUpdate(u: SessionUpdate.ToolCallUpdate, now: Long): Step {
        val blank = Step(u.toolCallId, kindOf(u.name, u.kind), u.name, u.title.orEmpty(), null, null, null,
            StepStatus.RUNNING, "", emptyList(), null, now, null)
        return apply(blank, u, now)
    }

    /** 失败、输出以 "Not run: " 开头的命令是被核心拦下的。 */
    private fun refine(s: Step): Step =
        if (s.status == StepStatus.FAILED && s.text.startsWith(NOT_RUN)) {
            s.copy(status = StepStatus.REFUSED, refusal = s.text.removePrefix(NOT_RUN).trim())
        } else {
            s
        }

    fun kindOf(name: String?, kind: ToolKind?): StepKind = when (name) {
        "shell" -> StepKind.COMMAND
        // apply_patch、view 是 LiteMiyu 3 的（view 是原生的，apply_patch 经命令调）；edit、write、read 是旧会话里的
        "edit", "write", "apply_patch" -> StepKind.EDIT
        "read", "view" -> StepKind.READ
        null -> when (kind) {
            ToolKind.EXECUTE -> StepKind.COMMAND
            ToolKind.EDIT -> StepKind.EDIT
            ToolKind.READ -> StepKind.READ
            else -> StepKind.OTHER
        }
        else -> StepKind.OTHER
    }

    private fun status(s: ToolCallStatus?): StepStatus? = when (s) {
        ToolCallStatus.PENDING -> StepStatus.PENDING
        ToolCallStatus.IN_PROGRESS -> StepStatus.RUNNING
        ToolCallStatus.COMPLETED -> StepStatus.DONE
        ToolCallStatus.FAILED -> StepStatus.FAILED
        else -> null
    }

    private fun StepStatus.ended(): Boolean =
        this == StepStatus.DONE || this == StepStatus.FAILED || this == StepStatus.REFUSED

    private fun texts(content: List<ToolCallContent>): String? {
        val parts = content.mapNotNull { (it as? ToolCallContent.Content)?.content as? ContentBlock.Text }
        return if (parts.isEmpty()) null else parts.joinToString("") { it.text }
    }

    private fun pictures(content: List<ToolCallContent>): List<ToolPicture> =
        content.mapNotNull { ((it as? ToolCallContent.Content)?.content as? ContentBlock.Image)?.let { i -> ToolPicture(i.data, i.mimeType) } }

    private fun diffs(content: List<ToolCallContent>): List<FileDiff> =
        content.filterIsInstance<ToolCallContent.Diff>().map { LineDiff.of(it.path, it.oldText, it.newText) }

    private fun JSONObject.optStringOrNull(key: String): String? = (opt(key) as? String)?.takeIf { it.isNotEmpty() }
}

/**
 * 收起那一行要的数（照终端 lm2-ui `transcript/steps.rs` 的 Tally）：几条命令、几处编辑、几个子代理、几条留言、几件别的工具、几段思考、
 * 几个出错，编辑加、删了几行，这一段从第一步开始到最后一步结束用了多久。
 */
data class Tally(
    val commands: Int,
    val edits: Int,
    val tools: Int,
    val thoughts: Int,
    val errors: Int,
    val added: Int,
    val removed: Int,
    val spanMs: Long,
    val thinkingMs: Long,
    /** 做事的只有一件（思考不算）。 */
    val lone: Boolean,
    /** 一段里只有一条命令、它有短标题时的短标题：收起那一行打头用它。 */
    val commandTitle: String?,
    /** 派出去的子代理。 */
    val agents: Int = 0,
    /** 给子代理的留言。 */
    val messages: Int = 0,
    /** 给别的会话的留言。 */
    val sessionMessages: Int = 0,
    /** 每一步都有真的用时（载入的历史里没有，[Step.timed]）。 */
    val timed: Boolean = true,
) {
    val doers: Int get() = commands + edits + tools + agents + messages + sessionMessages

    companion object {
        fun of(all: List<Step>, now: Long): Tally {
            // 还在准备的那一步不算（终端收起那一行也不数它）
            val steps = if (all.any { it.preparing }) all.filterNot { it.preparing } else all
            var commands = 0
            var edits = 0
            var tools = 0
            var agents = 0
            var messages = 0
            var sessionMessages = 0
            var thoughts = 0
            var errors = 0
            var added = 0
            var removed = 0
            var thinking = 0L
            for (s in steps) {
                val failed = s.status == StepStatus.FAILED || s.status == StepStatus.REFUSED
                if (failed) errors++
                when (s.kind) {
                    StepKind.THOUGHT -> {
                        thoughts++
                        thinking += (s.endedAt ?: now) - s.startedAt
                    }
                    StepKind.COMMAND -> commands++
                    // 出错、被拒的编辑没改成：算一件工具、一个错，不算编辑，也不算加减的行数。
                    StepKind.EDIT -> if (failed) tools++ else {
                        edits++
                        for (d in s.diffs) {
                            added += d.added
                            removed += d.removed
                        }
                    }
                    StepKind.READ -> tools++
                    StepKind.OTHER -> when (s.tool) {
                        "subagent", "agent" -> agents++
                        "message_agent" -> messages++
                        "send_message" -> sessionMessages++
                        else -> tools++
                    }
                }
            }
            // 外层 `shell` 里经命令改的文件（`apply_patch` 的卡片，一个文件一份对比）也算编辑，接加减的行数（终端 `Tally::count_at`，
            // 终端把补丁拆成一个文件一步）；别的内层调用不另数。只有一条命令的那几样（短标题、做事的只有一件）照旧只看外层。
            var innerEdits = 0
            for (s in steps) for (i in s.inner) {
                if (i.kind != StepKind.EDIT || i.status == StepStatus.FAILED || i.status == StepStatus.REFUSED) continue
                // 一个文件可能有几块对比（核心一块报一份），照文件数
                innerEdits += i.diffs.map { it.path }.distinct().size
                for (d in i.diffs) {
                    added += d.added
                    removed += d.removed
                }
            }
            val first = steps.minOfOrNull { it.startedAt }
            val last = steps.maxOfOrNull { it.endedAt ?: now }
            val span = if (first != null && last != null) maxOf(0L, last - first) else 0L
            val title = if (commands == 1) {
                steps.firstOrNull { it.kind == StepKind.COMMAND }?.description?.takeIf { it.isNotBlank() }
            } else {
                null
            }
            val doers = commands + edits + tools + agents + messages + sessionMessages
            return Tally(commands, edits + innerEdits, tools, thoughts, errors, added, removed, span, thinking,
                doers == 1, title, agents, messages, sessionMessages, steps.all { it.timed })
        }
    }
}
