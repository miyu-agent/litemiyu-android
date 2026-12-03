package io.github.miyu_agent.litemiyu.ui.chat

import kotlin.math.max

/**
 * 一段时间线自己收起时上面的内容要往下走多少、每一帧走到哪（[Follower.folding]，照 miyu-web `follow.js` 的 `folding`、`foldTop`）：
 * 第一次对账时照收完以后的样子算好一共要走多少（[move]：收得比「还能垫的」多出来的那一截），之后每一帧走到「曲线(k) × 一共」，
 * 和收起的动画同时开始、同样长（[start]..[end]）、同一条曲线（[Tl.Ease]）。[gone] 是这一段净变矮多少，[carry] 是上一段没走完的。
 */
internal class FoldPlan(val start: Long, val end: Long, val gone: Float, val carry: Float) {
    /** 一共要往下走多少；-1 是还没算（第一次对账时算）。 */
    var move = -1f

    /** 已经走了多少（[Follower] 照真放到的地方记）。 */
    var done = 0f

    /** 没走完的（下一段接着收时带过去）。 */
    fun left(): Float = max(0f, move - done)

    /**
     * 这一帧还要往下走多少（不小于 0）；收完了的交回 null。[padNow] 是上面的内容不动时底下要垫多少（负的是最新的内容还有这么多藏在
     * 视口下面），[view] 视口多高，[ext] 这一帧内容变了多少（收起的第一帧已经收了 -ext），[keep] 底下最多垫视口的几成。
     * 往下走的不超过垫着的：不然空白成了负的，列表要离开底。
     */
    fun step(now: Long, padNow: Float, view: Int, ext: Float, keep: Float): Float? {
        if (now >= end) return null
        if (move < 0f) {
            val left = gone - max(0f, -ext)
            move = max(0f, left - (view * keep - padNow)) + carry
        }
        val k = ((now - start).toFloat() / (end - start)).coerceIn(0f, 1f)
        val want = move * Tl.Ease.transform(k)
        return (want - done).coerceIn(0f, max(0f, padNow))
    }
}
