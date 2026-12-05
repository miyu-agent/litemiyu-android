package io.github.miyu_agent.litemiyu.ui.chat

/**
 * 视口变高的那几帧只露、不推（docs/02 第十一节第 19 条，[Follower] 用；纯函数，JVM 测试守着）。
 *
 * 键盘在收、输入框上面那一叠在收时，列表的视口一帧一帧变高：底下还没滑上来的（[Follower.glide]，藏在下沿外面的）只由视口多出来的那截
 * 露出来，不照键盘的进度缩、不自己滑；这几帧里底下发生的别的变化（跟着键盘长出来的运行状态行、收尾行长出来的那截）也只改藏着多少，
 * 正文不动。视口不再变高以后还藏着的才滑上来：等于「放不放得下」照变完以后的视口判。
 */
object Reveal {
    /**
     * 键盘在动的这一帧还没滑上来的（[glide]）怎么变：键盘在弹出（[closing] 为假，这一帧视口没变高）照键盘的进度缩，和键盘同时停
     * （[left0] 是上一帧还要走的，[left] 是这一帧还要走的）；键盘在收的不动（由视口多出来的抵，[Follower.measured] 的 base 那一段）。
     * 键盘往哪走照键盘自己的方向，不照这一帧视口变没变：视口比键盘晚一帧，键盘最后一截低于输入框那一行时视口不动。
     */
    fun keyboardGlide(glide: Float, left0: Int, left: Int, dv: Int, closing: Boolean): Float {
        if (left0 <= 0 || glide == 0f || dv > 0 || closing) return glide
        val g = if (left > 0) glide * (left.toFloat() / left0).coerceAtMost(1f) else 0f
        return if (kotlin.math.abs(g) < 0.5f) 0f else g
    }

    /**
     * 视口这一次矮了 [shrink]（输入框上面那一叠长出来），垫的空白吃掉了 [ate]：剩下的要藏到下沿外面多少（加进还没滑上来的）。只在键盘
     * 在收（[keyboardLeft] 大于 0 且 [closing]）时藏，别的时候照第 18 条把正文顶上去。
     */
    fun hide(shrink: Int, ate: Int, keyboardLeft: Int, closing: Boolean): Int =
        if (keyboardLeft > 0 && closing) (shrink - ate).coerceAtLeast(0) else 0

    /** 这一帧视口在变高（[dv] 大于 0，或者键盘在收）：下一帧还没滑上来的不自己滑。 */
    fun growing(dv: Int, keyboardLeft: Int, closing: Boolean): Boolean = dv > 0 || (keyboardLeft > 0 && closing)

    /**
     * 一轮在跑、视口变高了 [room]（输入框上面那一叠收回去：子代理状态行没了、提示条点掉）时正文跟着输入区落回多少（第 18 条：只垫回它出来时
     * 吃掉的 [ate]，顶上去的那一截落回）。最老的那一行在视口里（[basePad] 大于 0：底下至少垫到它顶在最上面）时落回不越过它：落到它顶在最上面为止，
     * 多的垫上（[padGoal] 是现在要垫的）。原来不管它，子代理状态行整块没了的那一帧正文跟着往下掉 168 像素、掉到最老的那一行下面空出 172 像素，
     * 下一轮来了新内容又一帧跳回去（帮手七十七逐帧量到）。
     */
    fun fall(room: Int, ate: Int, basePad: Int, padGoal: Int): Int {
        val back = (room - ate).coerceAtLeast(0)
        if (basePad <= 0) return back
        return minOf(back, (room - (basePad - padGoal)).coerceAtLeast(0))
    }
}
