package io.github.miyu_agent.litemiyu.ui.flash

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * 顶上那一条提示（[Flash]）不依赖界面的几样判断（docs/02 第四节「提示」）：停多久、新来的一句是替掉还是接着停、手指松开以后是收起还是弹回去、
 * 停在哪、最宽多宽。单元测试 `FlashPlanTest`。
 */
internal object FlashPlan {
    /** 短的停 2 秒（同系统 Toast 的 `LENGTH_SHORT`、miyu-web 的 `toast`）。 */
    const val SHORT_MS = 2000

    /** 长的停 3.5 秒（同系统 Toast 的 `LENGTH_LONG`）。 */
    const val LONG_MS = 3500

    /** 手按住又松开（没收）以后至少再停这么久，不一松手就走。 */
    const val AFTER_HOLD_MS = 1000

    /** 停多久：短的、长的照上面；[recommended] 是系统「无障碍 › 操作的时长」给的（系统的 Toast 也照它延长），只会更长。 */
    fun durationMs(long: Boolean, recommended: (Int) -> Int = { it }): Int {
        val base = if (long) LONG_MS else SHORT_MS
        return max(base, recommended(base))
    }

    /** 新来的一句怎么办。 */
    enum class Arrive {
        /** 正显示着同一句（没在收）：不重新闪，接着停（停到两个里晚的那个）。 */
        EXTEND,

        /** 别的一句，或者同一句正在收：替掉正在显示的（原来的当场拿掉，新的从头出来），不排队、不叠着。 */
        REPLACE,
    }

    fun arrive(showing: String?, leaving: Boolean, text: String): Arrive =
        if (showing != null && !leaving && showing == text) Arrive.EXTEND else Arrive.REPLACE

    /** 接着停时新的到期时刻：不比原来的早。 */
    fun extendUntil(until: Long, now: Long, durationMs: Int): Long = max(until, now + durationMs)

    /** 手指松开以后。 */
    enum class Release {
        /** 点了一下：收起。 */
        TAP,

        /** 往上划得够远或者够快：接着往上收走。 */
        AWAY,

        /** 拖了一点又放下：弹回原处，接着停。 */
        BACK,
    }

    /**
     * [dy] 是手指从按下到松开竖着走了多少像素（往上是负的），[velocity] 是松开那一刻竖着的速度（像素每秒，往上是负的），
     * [height] 是提示的高，[slop] 是系统认作「拖」的最小距离，[flingVelocity] 是认作「甩」的最小速度。
     */
    fun release(dy: Float, velocity: Float, height: Int, slop: Int, flingVelocity: Float): Release = when {
        abs(dy) < slop && abs(velocity) < flingVelocity -> Release.TAP
        dy < 0 && (dy <= -height / 2f || velocity <= -flingVelocity) -> Release.AWAY
        else -> Release.BACK
    }

    /** 最多几行：一段（一行一样，撤回以后合成的那种）最多折两行，再长末尾省略；最多 [MAX_LINES] 行。 */
    fun maxLines(text: String): Int = min(MAX_LINES, 2 * (text.count { it == '\n' } + 1))

    const val MAX_LINES = 6

    /** 拖着的时候提示跟着手指往上走多少（往下不跟），淡到多少：走了一个提示的高就全淡了。 */
    fun dragOffset(dy: Float): Float = min(0f, dy)

    fun dragAlpha(dy: Float, height: Int): Float = if (height <= 0) 1f else (1f + min(0f, dy) / height).coerceIn(0f, 1f)

    /**
     * 停在哪（离窗口顶上的像素）：让开状态栏、刘海（[safeTop]），再让开 56dp 的顶栏（各页的顶栏都是 56dp），下面空 [gap]。
     * 窗口很矮（横屏、分屏）时也不出窗口：最多到窗口高减去提示的一行高的位置。
     */
    fun top(safeTop: Int, bar: Int, gap: Int, windowHeight: Int, minHeight: Int): Int =
        max(0, min(safeTop + bar + gap, windowHeight - minHeight))

    /** 最宽多宽：窗口宽减去两边让开的（刘海、导航栏的那一侧）和各 16dp 的边，再不超过 [cap]。 */
    fun maxWidth(windowWidth: Int, safeLeft: Int, safeRight: Int, margin: Int, cap: Int): Int =
        max(0, min(windowWidth - safeLeft - safeRight - 2 * margin, cap))
}
