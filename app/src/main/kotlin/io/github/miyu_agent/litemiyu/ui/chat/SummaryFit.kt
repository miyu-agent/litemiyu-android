package io.github.miyu_agent.litemiyu.ui.chat

/**
 * 时间线收起那一行放不下时怎么省（照终端 `lm2-ui/src/ui/timeline/summary.rs` 的 `clip_title`、蓝图 `tui.md`「窗口小的时候」第 4 条；
 * miyu-web `.tl-summary-text` 也是 `white-space: pre`，只一行）：不折行。
 * - 放得下：整行。
 * - 放不下、打头的是短标题：截短标题（末尾「…」），后面的次数、用时留着；
 * - 短标题截到连两个字都放不下、或者没有短标题：整行从末尾截（末尾「…」）。
 * 宽度是像素（量好的），[room] 是这一行能用的宽（去掉末尾的箭头）。
 */
object SummaryFit {
    sealed interface Fit
    data object Whole : Fit
    /** 短标题最多这么宽（不含后面的部分）。 */
    data class ClipTitle(val titleMax: Float) : Fit
    data object ClipLine : Fit

    /** [title] 是短标题的宽（没有短标题是 null），[rest] 是后面各格连起来的宽，[twoChars] 是短标题留两个字（加「…」）要多宽。 */
    fun of(title: Float?, rest: Float, room: Float, twoChars: Float): Fit {
        val total = (title ?: 0f) + rest
        if (total <= room) return Whole
        if (title == null) return ClipLine
        val left = room - rest
        return if (left >= twoChars) ClipTitle(left) else ClipLine
    }
}
