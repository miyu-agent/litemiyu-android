package io.github.miyu_agent.litemiyu.engine

/**
 * 把一个会话写成 Markdown（导出、分享整段对话；功能对照第 13 项）。核心经 ACP 不给导出（只认 `/compact`、`/clear`），所以照手上
 * 这个会话的记录拼。写法照终端 `/export`（lm2-ui `core/engine/export.rs`）：标题（没起的写会话编号），一轮一轮 `## 你`、`## 回答`，
 * 回答里做过的一步一行，最后是这一轮说的话；再照 miyu-web 导出框「仅导出对话为 Markdown 文件」那一种补两样能选的（`export-dialog.js`）：
 * 带不带思考，工具写一行还是全文（命令、输出、改动）；每一轮末尾一行小字写这一轮的时间、模型、用量（核心写好的那一行）。
 *
 * 纯函数，不碰界面、不碰核心，单元测试直接调。
 */
object Export {
    /** 能选的：[thinking] 带思考（miyu-web 这一种默认带）；[fullTools] 工具写全文（默认一行，同终端）。 */
    data class Options(val thinking: Boolean = true, val fullTools: Boolean = false)

    /** 写进文件的几个词（照界面语言）：「你」「回答」（终端 `session.you`、`session.reply`），一步失败、没执行时接的字。 */
    data class Words(val you: String, val reply: String, val thought: String, val failed: String, val refused: String, val report: String = "")

    /** 一段输出、一处改动最多写几行（太长的截掉、写明还有几行），免得一条三百行的命令把文件撑满。 */
    const val MAX_LINES = 200

    /**
     * [items] 是这个会话的消息列表（[Transcript.snapshot]）；[pending] 是还在跑的那一轮已经出了的回答（它还没有脚注，[Footer.answer]
     * 里没有它）。
     */
    fun markdown(title: String?, sessionId: String, items: List<ChatItem>, options: Options, words: Words, pending: String = ""): String {
        val out = StringBuilder()
        out.append("# ").append(title?.takeIf { it.isNotBlank() }?.let(::oneLine) ?: sessionId).append("\n\n")
        var replyOpen = false
        fun reply() {
            if (!replyOpen) out.append("## ").append(words.reply).append("\n\n")
            replyOpen = true
        }
        var steps = false
        fun endSteps() {
            if (steps) out.append('\n')
            steps = false
        }
        for (item in items) {
            when (item) {
                is ChatItem.User -> {
                    endSteps()
                    replyOpen = false
                    out.append("## ").append(words.you).append("\n\n")
                    val text = item.text.trimEnd()
                    if (text.isNotEmpty()) out.append(text).append("\n\n")
                    for (f in item.files) out.append("- ").append(f.name).append('\n')
                    if (item.files.isNotEmpty()) out.append('\n')
                }
                is ChatItem.Woke -> {
                    endSteps()
                    reply()
                    for (l in item.lines.ifEmpty { listOf(words.report) }) out.append("● ").append(oneLine(l)).append('\n')
                    out.append('\n')
                }
                is ChatItem.Steps -> {
                    reply()
                    for (s in item.steps) {
                        if (s.preparing) continue
                        if (s.kind == StepKind.THOUGHT) {
                            if (!options.thinking || s.text.isBlank()) continue
                            endSteps()
                            out.append("> **").append(words.thought).append("**\n>\n")
                            for (l in s.text.trim().lines()) out.append("> ").append(l).append('\n')
                            out.append('\n')
                            continue
                        }
                        steps = true
                        out.append("- ").append(stepLine(s, words)).append('\n')
                        if (options.fullTools) full(out, s)
                        // 经命令调的工具（[Step.inner]）：接在外层那一行下面、缩进一格
                        for (i in s.inner) {
                            out.append("  - ").append(stepLine(i, words)).append('\n')
                            if (options.fullTools) full(out, i, "  ")
                        }
                    }
                }
                is ChatItem.Asked -> {
                    reply()
                    val r = item.record
                    if (r is AskRecord.Answered) for (row in r.rows) {
                        steps = true
                        // 问题的原文和回答（同正文里画的，2026-12-07 起不写短名）
                        out.append("- ").append(oneLine(row.question)).append(" → ").append(row.answer?.let(::oneLine) ?: "—").append('\n')
                    }
                }
                is ChatItem.Footer -> {
                    endSteps()
                    if (item.answer.isNotBlank()) {
                        reply()
                        out.append(item.answer.trim()).append("\n\n")
                    }
                    val line = item.usage?.parts?.takeIf { it.isNotEmpty() }?.joinToString(" · ")
                        ?: listOfNotNull(item.model, item.elapsedMs?.let { "%.1fs".format(java.util.Locale.ROOT, it / 1000.0) }).joinToString(" · ")
                    val outcome = when (val o = item.outcome) {
                        is TurnOutcome.Failed -> o.message
                        else -> null
                    }
                    outcome?.let { out.append("> ").append(oneLine(it)).append("\n\n") }
                    if (line.isNotEmpty()) out.append("<sub>").append(escapeHtml(line)).append("</sub>\n\n")
                    replyOpen = false
                }
                is ChatItem.Answer, is ChatItem.Notice -> Unit
            }
        }
        endSteps()
        if (pending.isNotBlank()) {
            reply()
            out.append(pending.trim()).append("\n\n")
        }
        return out.toString().trimEnd() + "\n"
    }

    /** 一步一行：核心起的标题；失败的、被拦下的接一句（照时间线上的写法）。 */
    private fun stepLine(s: Step, words: Words): String {
        val base = oneLine(s.title.ifBlank { s.tool ?: "" })
        return when (s.status) {
            StepStatus.REFUSED -> "$base · ${words.refused}${s.refusal?.let(::oneLine) ?: ""}"
            StepStatus.FAILED -> "$base · ${words.failed}"
            else -> base
        }
    }

    /** 工具写全文：命令本身、输出（核心给的文字结果）、改动（统一的差异写法）。都放进围栏，按最长的反引号多加一个。 */
    private fun full(out: StringBuilder, s: Step, indent: String = "") {
        s.command?.takeIf { it.isNotBlank() }?.let { fence(out, "sh", it, indent) }
        if (s.diffs.isEmpty()) s.text.takeIf { it.isNotBlank() }?.let { fence(out, "", it, indent) }
        for (d in s.diffs) {
            val body = d.lines.joinToString("\n") { l ->
                when (l.kind) {
                    DiffKind.ADDED -> "+" + l.text
                    DiffKind.REMOVED -> "-" + l.text
                    DiffKind.SAME -> " " + l.text
                }
            }
            fence(out, "diff", "--- ${d.path}\n+++ ${d.path}\n$body", indent)
        }
    }

    private fun fence(out: StringBuilder, lang: String, text: String, indent: String = "") {
        val lines = text.trimEnd().lines()
        val shown = if (lines.size > MAX_LINES) lines.take(MAX_LINES) + "… (${lines.size - MAX_LINES} more lines)" else lines
        val longest = Regex("`+").findAll(text).maxOfOrNull { it.value.length } ?: 0
        val ticks = "`".repeat(maxOf(3, longest + 1))
        val pad = "  $indent"
        out.append(pad).append(ticks).append(lang).append('\n')
        for (l in shown) out.append(pad).append(l).append('\n')
        out.append(pad).append(ticks).append('\n')
    }

    private fun oneLine(text: String): String = text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.joinToString(" ")

    private fun escapeHtml(text: String): String = text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

    /**
     * 文件名（不带扩展名，照 miyu-web `fileBase`）：会话的标题，去掉文件名里不能有的字、前后的空白和点，最多 80 个字；没有标题、
     * 剩下空的照终端写 `litemiyu-session-<短编号>`（会话编号最后 8 个字）。
     */
    fun fileBase(title: String?, sessionId: String): String {
        val cleaned = (title ?: "").replace(Regex("[\\\\/:*?\"<>|\\u0000-\\u001f\\u007f]"), " ").replace(Regex("\\s+"), " ").trim()
        val cut = cleaned.codePoints().limit(80).toArray().let { String(it, 0, it.size) }.trim('.', ' ')
        return cut.ifEmpty { "litemiyu-session-" + sessionId.takeLast(8) }
    }
}
