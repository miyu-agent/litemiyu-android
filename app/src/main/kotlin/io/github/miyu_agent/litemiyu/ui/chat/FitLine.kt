package io.github.miyu_agent.litemiyu.ui.chat

/*
 * 一轮下面那一行和输入框下面的状态行放不下时怎么排（docs/02 第八节第 8 条：照终端 `lm2-ui/src/ui/footer.rs`、`done_row.rs`）。
 * 这里不碰界面：给定各段的字、量字宽的办法（界面上是 TextMeasurer，测试里是假的）和可用的宽度，交回怎么排。
 * 两行的共同点：省略号只会出现在末尾，开头不出现省略号。
 */

internal const val ELLIPSIS = "…"

/** 两段之间的分隔。 */
internal const val SEP = " · "

/** 一轮下面那一行折下来的那一行打头的字（终端 `done_row.rs`）。 */
internal const val WRAP_LEAD = "· "

/**
 * 一轮下面那一行怎么排（终端 `done_row.rs` 的 `pieces`）：不省略、不缩写任何一段，一段一段往这一行上放，放不下的那一段折到
 * 下一行、以「· 」打头；只有一段（连打头的「· 」）比一整行还宽时才从末尾截掉加 `…`。交回每一行的字。
 */
internal fun doneLines(parts: List<String>, room: Int, measure: (String) -> Int): List<String> {
    val out = mutableListOf<String>()
    var line = ""
    for ((k, cell) in parts.withIndex()) {
        if (k > 0 && line.isNotEmpty() && measure(line + SEP + cell) > room) {
            out += line
            line = ""
        }
        val lead = when {
            k == 0 -> ""
            line.isEmpty() -> WRAP_LEAD
            else -> SEP
        }
        val piece = lead + cell
        line = if (line.isEmpty() && measure(piece) > room) clipEnd(piece, room, measure) else line + piece
    }
    if (parts.isNotEmpty()) out += line
    return out
}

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

/** 状态行左边模型那一格写多全（终端 `footer.rs` 的 `Model`），[statusFit] 从全的往窄里挑。 */
internal enum class ModelForm {
    /** 模型编号接暗色的供应商名。 */
    FULL,

    /** 模型编号只写最后一段（`opencode-go/deepseek-v4.1-flash` 写 `deepseek-v4.1-flash`），供应商名照写。 */
    SHORT,

    /** 只写最后一段，供应商名也收掉（最窄的时候）。 */
    BARE,
    ;

    /** 这一种写法下模型编号写成什么。 */
    fun name(model: String): String = if (this == FULL) model else model.substringAfterLast('/')

    /** 这一种写法写不写供应商名。 */
    val provider: Boolean get() = this != BARE
}

/**
 * 状态行右边每一格放不下时谁先丢（数小的先丢，终端 `usage_cell.rs` 的 keep）：上下文（圆环）留到最后，卡住的红字其次，
 * 累计、花费比供应商名先丢（[EARLY]）。
 */
internal object Keep {
    const val CONTEXT = 6
    const val STATE = 5
    const val TOTAL = 3
    const val SPENT = 2

    /** 不过它的格子（累计、花费）比供应商名先丢；比它大的比供应商名晚丢。 */
    const val EARLY = TOTAL
}

/** 状态行怎么排：左边用哪一种写法，右边哪几格留下（照传进来的先后）。 */
internal data class StatusFit(val form: ModelForm, val kept: List<Boolean>)

/**
 * 状态行怎么排（终端 `footer.rs` 的 `split`）：左边从全的到窄的三种，右边的格子全放得下就用全的；放不下时先缩模型编号，
 * 再照 [chooseCells] 从右往左整段丢花费、累计，这些都丢了还放不下才收供应商名，上下文留到最后。
 *
 * [keeps] 是右边每一格的 [Keep]；[leftWidth] 量左边那一种写法的整段字；[rightWidth] 量右边留下的那几格（连分隔、圆环、
 * 内边距，什么都不留时是 0）；[gap] 是左右两段之间至少空多少；[room] 是整行可用的宽度。左边选定以后实在放不下，界面上
 * 照 [clipEnd] 从末尾截。
 */
internal fun statusFit(
    keeps: List<Int>,
    room: Int,
    gap: Int,
    leftWidth: (ModelForm) -> Int,
    rightWidth: (List<Boolean>) -> Int,
): StatusFit {
    val all = keeps.map { true }
    val late = keeps.map { it > Keep.EARLY }
    fun fits(form: ModelForm, kept: List<Boolean>) = leftWidth(form) + gap + rightWidth(kept) <= room
    val form = when {
        fits(ModelForm.FULL, all) -> ModelForm.FULL
        fits(ModelForm.SHORT, late) -> ModelForm.SHORT
        else -> ModelForm.BARE
    }
    val left = minOf(leftWidth(form), room)
    return StatusFit(form, chooseCells(keeps, room - left - gap, rightWidth))
}

/**
 * 右边哪几格留下（终端 `footer.rs` 的 `choose`）：照 keep 从大到小（一样的照原来的先后）一格一格加，头一个放不下的连同比它
 * 先丢的都不要（整段省，不拿后面短的补空）。
 */
internal fun chooseCells(keeps: List<Int>, room: Int, width: (List<Boolean>) -> Int): List<Boolean> {
    val kept = MutableList(keeps.size) { false }
    for (i in keeps.indices.sortedWith(compareByDescending<Int> { keeps[it] }.thenBy { it })) {
        kept[i] = true
        if (width(kept) > room) {
            kept[i] = false
            break
        }
    }
    return kept
}
