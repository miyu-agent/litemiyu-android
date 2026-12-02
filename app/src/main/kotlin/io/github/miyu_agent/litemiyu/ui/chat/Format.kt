package io.github.miyu_agent.litemiyu.ui.chat

import android.content.res.Resources
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.engine.Step
import io.github.miyu_agent.litemiyu.engine.StepKind
import io.github.miyu_agent.litemiyu.engine.Tally
import java.util.Locale

/** 对话页上的数和几行字的写法（照终端界面）。 */
object Format {
    /** token 数：1234 → 1.2k，128000 → 128k，1000000 → 1M。 */
    fun tokens(n: Long): String = when {
        n < 1_000 -> n.toString()
        n < 1_000_000 -> trim(n / 1_000.0) + "k"
        else -> trim(n / 1_000_000.0) + "M"
    }

    /** 百分比：不到 10 的留一位小数（0.5、4.2），以上取整。 */
    fun percent(used: Long, size: Long): String {
        if (size <= 0) return "0"
        val p = used * 100.0 / size
        return if (p < 10) trim(p) else p.toLong().toString()
    }

    private fun trim(v: Double): String {
        val s = String.format(Locale.ROOT, "%.1f", v)
        return s.removeSuffix(".0")
    }

    /** 脚注里的用时：不到一分钟写 8.4s，以上写 1m 3s。 */
    fun elapsed(ms: Long): String = if (ms < 60_000) {
        String.format(Locale.ROOT, "%.1fs", ms / 1000.0)
    } else {
        clock((ms + 500) / 1000)
    }

    /** 收起那一行末尾的用时：整秒，不到一秒的写 1s。 */
    fun seconds(ms: Long): String = clock(maxOf(1L, (ms + 500) / 1000))

    private fun clock(totalSeconds: Long): String {
        val m = totalSeconds / 60
        val s = totalSeconds % 60
        return when {
            m == 0L -> "${s}s"
            m < 60 -> "${m}m ${s}s"
            else -> "${m / 60}h ${m % 60}m"
        }
    }

    /**
     * 收起的那一行（照终端 `ui/timeline/summary.rs`）：
     * - 只想过：「思考了 3s」；
     * - 一段里只有一条命令、它有短标题：短标题打头；
     * - 别的按类数：执行了 N 条命令 / 使用了 N 个工具 / 编辑了 N 处 打头，后面跟别的类、思考、错误，最后是用时。
     * 编辑的那一格后面另接加减的行数（由界面上色），这里交回各格的字和「编辑」那一格的下标。
     */
    fun summary(res: Resources, t: Tally): Summary {
        if (t.doers == 0) {
            return Summary(listOf(res.getString(R.string.thought_for, seconds(t.thinkingMs))), -1, -1)
        }
        val parts = ArrayList<String>()
        var editsAt = -1
        fun plural(id: Int, n: Int) = res.getQuantityString(id, n, n)
        when {
            t.commandTitle != null -> parts += t.commandTitle
            t.commands > 0 -> parts += plural(R.plurals.summary_ran, t.commands)
            t.tools > 0 -> parts += plural(R.plurals.summary_used, t.tools)
            else -> {
                editsAt = 0
                parts += plural(R.plurals.summary_made, t.edits)
            }
        }
        val lead = when {
            t.commandTitle != null || t.commands > 0 -> "commands"
            t.tools > 0 -> "tools"
            else -> "edits"
        }
        if (lead != "edits" && t.edits > 0) {
            editsAt = parts.size
            parts += plural(R.plurals.summary_edits, t.edits)
        }
        if (lead != "tools" && t.tools > 0) parts += plural(R.plurals.summary_tools, t.tools)
        if (t.thoughts > 0) parts += plural(R.plurals.summary_thoughts, t.thoughts)
        var errorsAt = -1
        if (t.errors > 0) {
            errorsAt = parts.size
            parts += plural(R.plurals.summary_errors, t.errors)
        }
        parts += seconds(t.spanMs)
        return Summary(parts, editsAt, errorsAt)
    }

    /** 收起那一行的各格；[editsAt] 后面接加减的行数，[errorsAt] 那一格用错误色（-1 是没有）。 */
    data class Summary(val parts: List<String>, val editsAt: Int, val errorsAt: Int)

    /** 正在进行时那一行写当前这一步在做什么。 */
    fun activity(res: Resources, step: Step?): String = when {
        step == null -> res.getString(R.string.thinking)
        step.kind == StepKind.THOUGHT -> res.getString(R.string.thinking)
        step.kind == StepKind.COMMAND -> step.description ?: step.command ?: step.title
        else -> step.title
    }
}
