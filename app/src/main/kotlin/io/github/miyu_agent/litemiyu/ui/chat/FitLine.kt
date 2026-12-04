package io.github.miyu_agent.litemiyu.ui.chat

/*
 * 放不下时截短的共用的几样（一轮下面那一行 [footerRows]、输入框第二行的模型 [modelChip]）：省略号只会出现在末尾，开头不出现省略号
 * （docs/02 第八节第 8 条）。输入框下面那一行怎么省在 UsageFit.kt。
 */

internal const val ELLIPSIS = "…"

/** 两段之间的分隔。 */
internal const val SEP = " · "

/** 一轮下面那一行折下来的那一行打头的字（终端 `done_row.rs`；怎么排在 [footerRows]）。 */
internal const val WRAP_LEAD = "· "

/** 放不下 [room] 时从末尾截掉、加 `…`（截在码点上，中文、表情不会被劈开）；连 `…` 都放不下时只交回 `…`。 */
internal fun clipEnd(text: String, room: Int, measure: (String) -> Int): String {
    if (measure(text) <= room) return text
    fun head(k: Int) = text.substring(0, text.offsetByCodePoints(0, k)) + ELLIPSIS
    return head(longestHead(text.codePointCount(0, text.length)) { measure(head(it)) <= room })
}

/** 前几个码点加 `…` 放得下（[fits]）：交回最多留几个码点（0 到 n - 1；一个都放不下时是 0）。 */
internal fun longestHead(n: Int, fits: (Int) -> Boolean): Int {
    var lo = 0
    var hi = n - 1
    var best = 0
    while (lo <= hi) {
        val mid = (lo + hi) ushr 1
        if (fits(mid)) {
            best = mid
            lo = mid + 1
        } else {
            hi = mid - 1
        }
    }
    return best
}

/** 一轮下面那一行模型那一格写多全（[footerRows] 从全的往窄里挑，照终端 `footer.rs` 的 `Model`）：写法见 [modelText]。 */
internal enum class ModelForm {
    /** 照核心给的（`magpie/opencode-go/deepseek-v4.1-flash`）。 */
    FULL,

    /** 只留第一段（供应商）和最后一段（`magpie/deepseek-v4.1-flash`）。 */
    SHORT,

    /** 只写最后一段（`deepseek-v4.1-flash`）。 */
    BARE,
}
