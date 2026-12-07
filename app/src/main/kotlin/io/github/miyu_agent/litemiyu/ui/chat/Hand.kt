package io.github.miyu_agent.litemiyu.ui.chat

/**
 * 人的手在不在滚列表（docs/02 第十一节第 4 条：人的手指永远赢）。列表自己的拖、甩看 `state.isScrollInProgress`；可是手指落在一步的详情里
 * 那几块能自己滚的东西上（命令的输出、读文件的结果、差异卡片，限高 300/320dp 的 `verticalScroll`）时，里面滚到头剩下的经嵌套滚动交给列表，
 * 列表是直接 `dispatchRawDelta` 挪的：`isScrollInProgress` 是假、列表的 interactionSource 里也没有拖的开始。跟随器原来把这一截当成「内容
 * 自己挪了」照钉着的规矩补回去，人往下滚一下就被拉回原处（帮手一百二十二）。这里接列表外面的嵌套滚动：里面谁在滚都经过这里。
 *
 * 一次手势从手指拖的头一下（[drag]）到甩出去的惯性走完（[lift]，嵌套滚动的 `onPostFling`）；中间惯性（[coast]）也算人的。手势中途那一块
 * 离开了组合（收起、换会话），收不到 `onPostFling`：最后一下过了 [STALE_NS] 不再算人在滚，不让跟随器一直停着。
 */
internal class Hand {
    /** 一次手势里（拖了、惯性还没走完）。 */
    var on = false
        private set
    private var at = 0L

    /** 这一次手势手指（和抬手以后的惯性）一共往哪走了多少（像素，竖着；往上推是负的），下一次手势开始才清。 */
    var dy = 0f
        private set

    /**
     * 手指拖了一下（[now] 纳秒）；是这一次手势的头一下时返回真（跟随器照「人往上滚就算离开」处理一次）。上一次手势没收到结束、
     * 已经过了 [STALE_NS] 的，这一下也算新的一次。
     */
    fun drag(now: Long, delta: Float = 0f): Boolean {
        val first = !on || now - at >= STALE_NS
        if (first) dy = 0f
        dy += delta
        on = true
        at = now
        return first
    }

    /** 抬手以后的惯性还在走（嵌套滚动里来源不是手指的那几下）。 */
    fun coast(now: Long, delta: Float = 0f) {
        if (!on) return
        at = now
        dy += delta
    }

    /** 惯性走完了：这一次手势结束，返回之前在不在一次手势里。 */
    fun lift(): Boolean {
        val was = on
        on = false
        return was
    }

    /** 现在算不算人在滚：列表自己在拖、在甩（[listScrolling]），或者一次手势还没结束。 */
    fun busy(now: Long, listScrolling: Boolean): Boolean = listScrolling || (on && now - at < STALE_NS)

    companion object {
        /**
         * 一次手势手指一共走了 [dy]（[Hand.dy]）算不算往底走：对话里往上推是往新的走。照手指算，不照列表第一行的序号：正文在出的时候
         * 底下一直加新的行，序号跟着变大，往底拖着拖着被算成了往上（帮手一百二十二量到慢拖一下五次里两次判反）。没挪动的（已经在底上又往
         * 下甩，列表到头了）也算往底走：在底上就接着跟（原来算成往上，在底上往下甩一下反而不跟了，新来的字被钉在下沿外面）。
         */
        fun towardBottom(dy: Float): Boolean = dy <= 0f

        /** 一次手势里最后一下过了这么久还没有下一下、也没有结束，不再算人在滚（纳秒）。 */
        const val STALE_NS = 1_000_000_000L
    }
}
