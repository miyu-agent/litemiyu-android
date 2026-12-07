package io.github.miyu_agent.litemiyu.ui.chat

/**
 * 输入框上面那一叠里每一样吃掉的垫的空白记在它自己的账上（docs/02 第十一节第 18 条「只垫回它出来时吃掉的那么多」）：长出来的那一样吃掉的，
 * 只有它收回去时才垫回。原来整叠一本账：一轮在跑时发出去那一下运行状态行跟着键盘长出来吃掉的 84 像素，点掉被系统暂停的提示条时
 * 跟着一起垫回，正文停高 84（帮手八十二）。只记在走的那几样（外面一层在走的，里面的不另记），每次对账（[step]）比上一次各变了多少。
 * 纯逻辑，JVM 测试守着（DockLedgerTest）。
 */
class DockLedger {
    private val heights = HashMap<Any, Int>()
    private val seen = HashMap<Any, Int>()
    private val ate = HashMap<Any, Int>()

    /** [owner] 现在多高（只在它在走、外面一层没在走时报）。 */
    fun report(owner: Any, h: Int) {
        heights[owner] = h
    }

    /**
     * [owner] 停下了（或者外面一层在走），现在高 [h]：不再算它的变化（账留着，它收的时候还要用），记下停着的高。它再走的头一帧照这个高比：
     * 原来停下时连这个高一起忘了，再走的头一帧「头一次报的算 0」，那一帧收掉的几像素不在这一次的变化里，记到了别人头上（帮手一百一十八：
     * 撤回排着的话，那一条收的头一帧 +3～12 被当成键盘让的，正文先往下几像素、再被键盘顶上去）。
     */
    fun still(owner: Any, h: Int) {
        heights.remove(owner)
        seen[owner] = h
    }

    /** [owner] 没了：连账一起去掉。 */
    fun drop(owner: Any) {
        heights.remove(owner)
        seen.remove(owner)
        ate.remove(owner)
    }

    /** 账上一共记着多少（量的日志用）。 */
    fun total(): Int = ate.values.sum()

    /** 人滚了、换了会话：账全清。 */
    fun forgetAte() = ate.clear()

    /** 对一次账：各样比上一次变了多少（头一次报的算 0）。 */
    fun step(): Map<Any, Int> {
        val d = HashMap<Any, Int>()
        for ((k, h) in heights) {
            d[k] = h - (seen[k] ?: h)
            seen[k] = h
        }
        return d
    }

    /** 这一次吃掉了 [use]：照长出来的那几样各长了多少分到它们的账上；没有长出来的（输入框多了一行）交回去，记在不分谁的账上。 */
    fun eat(use: Int, d: Map<Any, Int>): Int {
        val grew = d.filterValues { it > 0 }
        val total = grew.values.sum()
        if (use <= 0 || total <= 0) return use
        var left = use
        val list = grew.entries.toList()
        list.forEachIndexed { i, (k, g) ->
            val share = if (i == list.lastIndex) left else (use.toLong() * g / total).toInt().coerceAtMost(left)
            ate[k] = (ate[k] ?: 0) + share
            left -= share
        }
        return left
    }

    /** 这一次在收的那几样账上还有多少（这一次它们最多垫回各自收的那么多）。 */
    fun owed(d: Map<Any, Int>): Int = d.entries.filter { it.value < 0 }.sumOf { (k, v) -> minOf(ate[k] ?: 0, -v) }

    /** 在收的那几样垫回（各自最多收的那么多），交回垫回了多少。 */
    fun repay(d: Map<Any, Int>): Int {
        var paid = 0
        for ((k, v) in d) {
            if (v >= 0) continue
            val a = ate[k] ?: continue
            val p = minOf(a, -v)
            if (a - p > 0) ate[k] = a - p else ate.remove(k)
            paid += p
        }
        return paid
    }
}
