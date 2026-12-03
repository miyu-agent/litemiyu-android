package io.github.miyu_agent.litemiyu.ui.chat

/*
 * 一轮下面那一行和输入框下面的状态行放不下时怎么排（docs/02 第七节第 3 条）。这里不碰界面：给定各段的字、量字宽的办法
 * （界面上是 TextMeasurer，测试里是假的）和可用的宽度，交回怎么排。真模型的编号很长（`magpie/opencode-go/deepseek-v4.1-flash`），
 * 规矩是模型名不许被挤到认不出来：先去掉前面的供应商编号，再折行，最后才省略；省略时省略号在前面、留住尾巴，至少留
 * [MIN_KEEP] 个字符。别的段只整段挪到下一行，不截。
 */

/** 省略模型名时至少留的字符数（按码点数，中文、表情都算一个）。 */
internal const val MIN_KEEP = 12

internal const val ELLIPSIS = "…"

/** 两段之间的分隔。 */
internal const val SEP = " · "

/**
 * 一轮下面那一行怎么排，交回每一行的字（一行或几行）。照这个次序试，放得下就停：
 * 1. 一行放全部，模型那一段依次试原样、去掉最前面的供应商编号、只留最后一个斜杠后面的（[modelVariants]）。
 * 2. 折成两行：第一行「时间 · 模型」（模型照上面的次序挑放得下的，都放不下就留住尾巴省略，至少 [MIN_KEEP] 个字符），
 *    第二行是其余的段。
 * 3. 第二行也放不下时按段折到下一行，不截任何一段；第一行连「时间 · …」加 [MIN_KEEP] 个字符都放不下（很窄、字很大）时，
 *    时间自己一行、模型另起一行。
 *
 * [modelAt] 是模型那一段的下标（[modelIndex]），没有模型时（-1）只按段折行。
 */
internal fun footerLines(parts: List<String>, modelAt: Int, room: Int, measure: (String) -> Int): List<String> {
    if (parts.isEmpty()) return emptyList()
    if (modelAt !in parts.indices) return wrapParts(parts, room, measure)
    val variants = modelVariants(parts[modelAt])
    for (v in variants) {
        val one = parts.mapIndexed { i, p -> if (i == modelAt) v else p }.joinToString(SEP)
        if (measure(one) <= room) return listOf(one)
    }
    val head = parts.subList(0, modelAt)
    val tail = parts.subList(modelAt + 1, parts.size)
    val prefix = if (head.isEmpty()) "" else head.joinToString(SEP) + SEP
    val first = variants.firstOrNull { measure(prefix + it) <= room }?.let { listOf(prefix + it) }
        ?: keepTail(variants.last(), prefix, room, measure).takeIf { measure(it) <= room }?.let { listOf(it) }
        // 「时间 · …」加 MIN_KEEP 个字符都放不下：时间自己一行，模型另起一行（单独一行时同样先试不省略的）。
        ?: (wrapParts(head, room, measure) + (variants.firstOrNull { measure(it) <= room } ?: keepTail(variants.last(), "", room, measure)))
    return first + wrapParts(tail, room, measure)
}

/** 模型那一段依次能缩成的样子：原样、去掉最前面的供应商编号、只留最后一个斜杠后面的（相同的只留一个）。 */
internal fun modelVariants(model: String): List<String> {
    val noProvider = model.substringAfter('/', model)
    val last = model.substringAfterLast('/', model)
    return listOf(model, noProvider, last).filter { it.isNotEmpty() }.distinct().ifEmpty { listOf(model) }
}

/**
 * 把 [text] 从前面省略到 `prefix + … + 尾巴` 放得进 [room]，尾巴尽量长、至少 [min] 个字符（原文不到 [min] 个就不省略）。
 * 放得下原样的不省略。至少的那几个字符也放不下时照样交回（调用的一方自己判断要不要另起一行）。
 */
internal fun keepTail(text: String, prefix: String, room: Int, measure: (String) -> Int, min: Int = MIN_KEEP): String =
    prefix + keepTailWith(text, room, min) { measure(prefix + it) }

/** 按段折行：一段一段往这一行上放，放不下就另起一行；不截任何一段（一段比一整行还宽时独占一行，界面上再省略）。 */
internal fun wrapParts(parts: List<String>, room: Int, measure: (String) -> Int): List<String> {
    val lines = mutableListOf<String>()
    var cur = ""
    for (p in parts) {
        if (cur.isEmpty()) {
            cur = p
        } else if (measure(cur + SEP + p) <= room) {
            cur += SEP + p
        } else {
            lines += cur
            cur = p
        }
    }
    if (cur.isNotEmpty()) lines += cur
    return lines
}

/**
 * 状态行怎么排：左边显示的模型名和跟在后面的几段（供应商、思考程度），右边用 [UsageCell.fits][io.github.miyu_agent.litemiyu.engine.UsageCell.fits]
 * 的第几种。
 */
internal data class StatusFit(val name: String, val provider: String?, val effort: String?, val right: Int)

/**
 * 状态行放不下时依次试（放得下就停）：
 * 1. 模型名 · 供应商 · 思考程度，右边全部；
 * 2. 模型名从前面省略、留住尾巴（`…deepseek-v4.1-flash · magpie`）；
 * 3. 右边收花费；4. 去掉「· 供应商」；5. 右边收缓存命中率；6. 去掉思考程度；
 *    2～6 省略模型名时最后一个斜杠后面的那一段整个留着（不少于 [MIN_KEEP] 个字符），留不住就往下一步；
 * 7. 都放不下（字很大或者窗口很窄）：右边留最少的（圆环和累计 token 一直在），模型名只留住尾巴、至少 [MIN_KEEP] 个字符；
 *    比手机窄得多的窗口里 [MIN_KEEP] 个也放不下时，界面上放不下的部分再从前面省略。
 *
 * [rightWidths] 是右边每一种（[UsageCell.fits] 的先后，一种比一种短）连圆环、内边距一起量出来的宽度，右边什么都没有时给 `[0]`；
 * [measureLeft] 量左边整段字（模型名、后面几段，和界面上显示的一样拼）；[room] 是整行可用的宽度。
 */
internal fun statusFit(
    name: String,
    provider: String?,
    effort: String?,
    rightWidths: List<Int>,
    room: Int,
    measureLeft: (name: String, provider: String?, effort: String?) -> Int,
): StatusFit {
    val widths = rightWidths.ifEmpty { listOf(0) }
    fun r(i: Int) = i.coerceAtMost(widths.lastIndex)
    // (留供应商, 留思考程度, 右边第几种)
    val steps = listOf(
        Triple(true, true, 0),
        Triple(true, true, 1),
        Triple(false, true, 1),
        Triple(false, true, 2),
        Triple(false, false, 2),
    )
    val lastSegment = name.substringAfterLast('/')
    val keep = maxOf(MIN_KEEP, lastSegment.codePointCount(0, lastSegment.length))
    for ((keepProvider, keepEffort, right) in steps) {
        val p = provider?.takeIf { keepProvider }
        val e = effort?.takeIf { keepEffort }
        val avail = room - widths[r(right)]
        val cut = keepTailWith(name, avail, keep) { measureLeft(it, p, e) }
        if (measureLeft(cut, p, e) <= avail) return StatusFit(cut, p, e, r(right))
    }
    val avail = room - widths.last()
    return StatusFit(keepTailWith(name, avail) { measureLeft(it, null, null) }, null, null, widths.lastIndex)
}

/** [keepTail] 的做法，量的是 [measure] 给的整段（名字前后还跟着别的字）。放得下原样的不省略。 */
private fun keepTailWith(text: String, room: Int, min: Int = MIN_KEEP, measure: (String) -> Int): String {
    if (measure(text) <= room) return text
    val n = text.codePointCount(0, text.length)
    if (n <= min) return text
    fun tail(k: Int) = ELLIPSIS + text.substring(text.offsetByCodePoints(text.length, -k))
    var lo = min
    var hi = n - 1
    var best = min
    while (lo <= hi) {
        val mid = (lo + hi) ushr 1
        if (measure(tail(mid)) <= room) {
            best = mid
            lo = mid + 1
        } else {
            hi = mid - 1
        }
    }
    return tail(best)
}
