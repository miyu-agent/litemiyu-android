package io.github.miyu_agent.litemiyu.engine

/**
 * 提问的抽屉怎么走（照 miyu-web `packages/asking/model.js` 在触屏上的那几条路，纯函数，画在 `ui/asking/`）：
 * 一次一道题；[tab] 等于题数时是「确认」页（两道题及以上才有）。
 *
 * - 单选：点一个选项就是选它、交这一道（只有一道题的直接交整份；几道的跳到下一道没答的，都答了到「确认」页）。
 * - 多选：点一项是勾上、取消；「提交」（后面还有题的是「下一题」）交这一道，一项没勾、也没写其他答案时点不了。
 * - 「输入其他答案」：保存了非空的字，单选的清掉选的项、交这一道；多选的照勾着的一起交这一道。空的不算答了。
 * - 补充：只记下（不跳题）。
 * - 「确认」页的「提交」交整份，没答的那道交空的（= 跳过那一道，miyu-web 的「提交」一直能点）。
 */
data class AskState(
    val tab: Int,
    val choice: List<Int?>,
    val checked: List<Set<Int>>,
    val custom: List<String>,
    val notes: List<String>,
    val done: List<Boolean>,
) {
    companion object {
        fun start(count: Int) = AskState(
            tab = 0,
            choice = List(count) { null },
            checked = List(count) { emptySet() },
            custom = List(count) { "" },
            notes = List(count) { "" },
            done = List(count) { false },
        )
    }
}

/** 点了一下以后：新的样子；[submit] 为真表示整份交出去。 */
data class AskMove(val state: AskState, val submit: Boolean = false)

object AskFlow {
    /** 两道题及以上有「确认」页。 */
    fun hasReview(qs: List<AskQuestion>): Boolean = qs.size > 1

    fun onReview(qs: List<AskQuestion>, s: AskState): Boolean = s.tab >= qs.size

    /** 换到第 [tab] 道（题数那一格是「确认」页）；超出的夹回去。 */
    fun goTo(qs: List<AskQuestion>, s: AskState, tab: Int): AskState {
        val last = if (hasReview(qs)) qs.size else qs.size - 1
        return s.copy(tab = tab.coerceIn(0, last.coerceAtLeast(0)))
    }

    /** 点了这一道的第 [index] 个选项。 */
    fun pick(qs: List<AskQuestion>, s: AskState, index: Int): AskMove {
        val t = s.tab
        val q = qs.getOrNull(t) ?: return AskMove(s)
        if (index !in q.options.indices) return AskMove(s)
        if (q.multiple) {
            val now = s.checked[t]
            return AskMove(s.copy(checked = s.checked.put(t, if (index in now) now - index else now + index)))
        }
        val answered = s.copy(choice = s.choice.put(t, index), custom = s.custom.put(t, ""))
        return advance(qs, answered.copy(done = answered.done.put(t, true)))
    }

    /** 多选题的主按钮能不能点：勾了至少一项，或者写了其他答案。 */
    fun multiReady(qs: List<AskQuestion>, s: AskState): Boolean {
        val q = qs.getOrNull(s.tab) ?: return false
        return q.multiple && (s.checked[s.tab].isNotEmpty() || s.custom[s.tab].isNotBlank())
    }

    /** 多选题点了「提交」「下一题」。 */
    fun submitMulti(qs: List<AskQuestion>, s: AskState): AskMove =
        if (multiReady(qs, s)) advance(qs, s.copy(done = s.done.put(s.tab, true))) else AskMove(s)

    /** 「输入其他答案」（没有选项的题就是它）保存了。 */
    fun saveOther(qs: List<AskQuestion>, s: AskState, text: String): AskMove {
        val t = s.tab
        val q = qs.getOrNull(t) ?: return AskMove(s)
        val value = text.trim()
        val withText = s.copy(custom = s.custom.put(t, value))
        if (value.isEmpty()) return AskMove(withText)
        val cleared = if (q.multiple) withText else withText.copy(choice = withText.choice.put(t, null))
        return advance(qs, cleared.copy(done = cleared.done.put(t, true)))
    }

    /** 补充保存了：只记下。 */
    fun saveNote(s: AskState, text: String): AskState = s.copy(notes = s.notes.put(s.tab, text.trim()))

    /** 「确认」页的「提交」。 */
    fun submitReview(s: AskState): AskMove = AskMove(s, submit = true)

    /** 答了一道：只有一道题的直接交；别的跳到下一道没答的，都答了到「确认」页。 */
    private fun advance(qs: List<AskQuestion>, s: AskState): AskMove {
        if (!hasReview(qs)) return AskMove(s, submit = true)
        val n = qs.size
        val next = (1..n).map { (s.tab + it) % n }.firstOrNull { !s.done[it] }
        return AskMove(s.copy(tab = next ?: n))
    }

    /** 第 [i] 道现在的回答（「确认」页、顶上的 ✓）：选的项（画出来的字）、自己写的，用 [sep] 接；没答的是 null。 */
    fun answerOf(qs: List<AskQuestion>, s: AskState, i: Int, sep: String): String? {
        val q = qs.getOrNull(i) ?: return null
        val parts = picked(q, s, i).map { q.options[it].shown } + listOfNotNull(s.custom[i].takeIf { it.isNotBlank() })
        return parts.takeIf { it.isNotEmpty() }?.joinToString(sep)
    }

    private fun picked(q: AskQuestion, s: AskState, i: Int): List<Int> =
        if (q.multiple) s.checked[i].sorted() else listOfNotNull(s.choice[i])

    /**
     * 交给核心的表单内容（elicitation 的 `content`，核心照 `forms.rs` 的 `answers` 读）：单选是选项的原字，多选是原字的列表，没有选项的题
     * 自己写的放进 qN，有选项的放进 qN_other。表单里没有「补充」这一格：补充的话也放进 qN_other（有其他答案时接在后面另起一行），
     * 核心交给模型的是「选的, 补充的话」。没答的不放。
     */
    fun content(qs: List<AskQuestion>, s: AskState): Map<String, Any> {
        val out = LinkedHashMap<String, Any>()
        for ((i, q) in qs.withIndex()) {
            val custom = s.custom[i].trim()
            if (q.options.isEmpty()) {
                if (custom.isNotEmpty()) out[q.field] = custom
                continue
            }
            val labels = picked(q, s, i).map { q.options[it].label }
            if (q.multiple) {
                if (labels.isNotEmpty()) out[q.field] = labels
            } else {
                labels.firstOrNull()?.let { out[q.field] = it }
            }
            val written = listOf(custom, s.notes[i].trim()).filter { it.isNotEmpty() }.joinToString("\n")
            if (written.isNotEmpty() && q.other != null) out[q.other] = written
        }
        return out
    }

    private fun <T> List<T>.put(i: Int, v: T): List<T> = mapIndexed { k, x -> if (k == i) v else x }
}
