package io.github.miyu_agent.litemiyu.engine

/**
 * 答完以后留在正文里的记录：回答了的每一问是问题的原文和下面的「→ 回答」（2026-12-07 项目主人：「提问，选择了回答之后显示的不是问题和
 * 回答」，终端同一天 DR-2 改成这样；原来照 miyu-web `packages/asking/report.js` 一道一行「短名：回答」，模型给了短名 `header` 的就看不到
 * 问题了），没答的写「未回答」，有补充的另起一行；没答成的（取消、打断这一轮：那一步失败了）一行「提问已取消」。
 */
sealed interface AskRecord {
    data class Answered(val rows: List<AskRow>) : AskRecord
    data object Cancelled : AskRecord
}

/** 一问：[question] 是问题的原文（短名 `header` 不用）；[answer] 是回答，没答的是 null；[note] 是补充。 */
data class AskRow(val question: String, val answer: String?, val note: String?)

object AskRecords {
    /** ask_user 的结果里一道的回答（lm2-core `resources/software/basesystem/ask_user/`）。 */
    private const val NO_ANSWER = "(no answer)"
    private const val NOTE_OPEN = " (note: "
    private const val END = "Go on with these answers in mind."
    private val ATTACHED = Regex(""" \(attached below: \d+\)""")
    private val LINE = Regex("""^"(.*)" = (.*)$""")

    /** 做完了的 ask_user 那一步留什么；不是 ask_user、还没做完的交回 null。 */
    fun of(step: Step): AskRecord? {
        if (step.tool != Steps.ASK_USER) return null
        return when (step.status) {
            StepStatus.DONE -> AskRecord.Answered(rows(step.asked, step.text))
            StepStatus.FAILED, StepStatus.REFUSED -> AskRecord.Cancelled
            else -> null
        }
    }

    /**
     * 照核心写给模型的结果（`"问的话" = 回答`，一道一行，最后一行「Go on with these answers in mind.」）一道一道认回去。
     * 有题目（那一步的参数）的照题目找，回答里有换行的也认得；没有的照每一行认。
     */
    fun rows(asked: List<AskedQuestion>?, output: String): List<AskRow> {
        val text = output.substringBeforeLast("\n$END").removeSuffix("\n")
        if (asked.isNullOrEmpty()) {
            return text.lines().mapNotNull { LINE.matchEntire(it) }.map { m -> row(m.groupValues[1], m.groupValues[2]) }
        }
        val starts = ArrayList<Int>()
        var from = 0
        for (q in asked) {
            val at = text.indexOf(prefix(q.question), from)
            starts += at
            if (at >= 0) from = at + prefix(q.question).length
        }
        return asked.mapIndexed { k, q ->
            val question = q.question
            val at = starts[k]
            if (at < 0) return@mapIndexed AskRow(question, null, null)
            val begin = at + prefix(q.question).length
            val end = starts.drop(k + 1).firstOrNull { it >= 0 }?.let { it - 1 } ?: text.length
            val r = row(question, text.substring(begin, end.coerceAtLeast(begin)))
            r.copy(answer = r.answer?.let { plain(q, it) })
        }
    }

    /** 选了的项照抽屉里画的字写：模型写在选项里的「(Recommended)」这一类去掉（抽屉里画成了标记）。 */
    private fun plain(q: AskedQuestion, answer: String): String =
        q.options.fold(answer) { a, o ->
            val (shown, rec) = AskQuestions.recommended(o.label)
            if (rec) a.replace(o.label, shown) else a
        }

    private fun prefix(question: String) = "\"$question\" = "

    private fun row(question: String, raw: String): AskRow {
        var answer = raw.trimEnd('\n')
        var note: String? = null
        val n = answer.lastIndexOf(NOTE_OPEN)
        if (n >= 0 && answer.endsWith(")")) {
            note = answer.substring(n + NOTE_OPEN.length, answer.length - 1)
            answer = answer.substring(0, n)
        }
        answer = ATTACHED.replace(answer, "")
        return AskRow(question, answer.takeIf { it.isNotBlank() && it != NO_ANSWER }, note)
    }
}
