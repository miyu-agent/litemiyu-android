package io.github.miyu_agent.litemiyu.ui.chat

import android.os.Build
import androidx.compose.foundation.lazy.LazyListItemInfo
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalConfiguration
import kotlin.math.roundToInt

/**
 * 排版的条件变了（转屏、分屏拖动、折叠屏开合、字体大小、显示大小、粗体字、换语言：docs/02 第十一节第 21 条）。这些配置变化不重建页面
 * （清单文件的 `configChanges`），列表照新的宽度、字号重排，每一行的高都变了：倒着排的列表照最底下那一行留位置，跟随器又照「内容自己
 * 挪了多少」去补，最上面看得见的那一条就换成了别的。这里改成：跟着在底的照旧在底；不在跟的（往上翻着、停在长回答的第一行）照
 * 「最上面看得见的那一条还是那一条」放回去：它的上沿离视口上沿和变以前一样远；它的上面一截在视口外面时，照露出来的比例放（宽了以后
 * 它变矮，照原来的像素放它可能整个跑到视口上面去）。
 *
 * 每一帧记下最上面看得见的那一行（[note]）；宽度或者 [config] 变了的那一帧（[check]），对账的参照清掉、没走完的走到头，
 * 交给 [Follower.measured] 里「第一次排版」那一支照 [Follower.keepTop] 放（同切回这个会话）。
 */
internal class Reflow {
    /** 列表的宽（像素）；-1 是还没排过。 */
    var width = -1

    /** 排版要看的配置（[ReflowOn] 交进来的）和上一次对账时的。 */
    var config: Any? = null
    var seen: Any? = null

    /** 上一帧最上面看得见的那一行：key、上沿离视口下沿多高（[Follower.edge]）、高。 */
    var topKey: Any? = null
    var topEdge = 0f
    var topSize = 0
    var topIndex = -1

    /**
     * 一次配置变化里连着几次重排（转屏时宽先变成横屏的、再变一个中间的、最后变成竖屏的，日志里 w=2160、936、1080）：头一次重排时记下的
     * 那一行（变以前最后一个稳定的排版里的）留到重排停了（[heldUntil]），后面几次照它放，中间那几次排版里的「最上面那一行」不覆盖它
     * （帮手九十二：中间那次把它换成了中间排版里的一行，最后照它放，往上翻着的位置丢了）。
     */
    var held: Held? = null
    var heldUntil = 0L

    class Held(val key: Any?, val was: Float, val size: Int, val index: Int)

    /** 这一帧的宽是 [w]：比上一次对账，宽或者配置变了没有（第一次排不算），并记下这一次的。 */
    fun changed(w: Int): Boolean {
        val c = (width >= 0 && w != width) || (seen != null && config != seen)
        width = w
        seen = config
        return c
    }

    companion object {
        /**
         * 最上面那一条重排以后上沿离视口上沿该多远：变以前是 [was]（负的是有一截在视口上面）、高 [oldSize]，现在高 [newSize]（没排出来是
         * null）。整个在视口里的照原来的像素；有一截在上面的照露出来的比例（不然变矮以后整个跑到视口上面去）。
         */
        /** 每一行这一次挪了多少（[moved]，上一次也看得见的那几行）：都一样（差不到 1 像素）的是整体挪了位置（滚），交回挪了多少；不一样的、没有的交回 null。 */
        fun shift(moved: List<Float>): Float? {
            if (moved.isEmpty()) return null
            val lo = moved.min()
            val hi = moved.max()
            return if (hi - lo < 1f) moved.first() else null
        }

        fun keepAt(was: Float, oldSize: Int, newSize: Int?): Float =
            if (was < 0f && newSize != null && oldSize > 0) was * newSize / oldSize else was
    }
}

/** 对话列表要照它重排的配置：变了的时候 [Follower] 照最上面那一条放回去。 */
@Composable
internal fun ReflowOn(follower: Follower) {
    val c = LocalConfiguration.current
    val weight = if (Build.VERSION.SDK_INT >= 31) c.fontWeightAdjustment else 0
    follower.reflow.config = ReflowKey(c.screenWidthDp, c.fontScale, c.densityDpi, weight, c.locales.toLanguageTags())
}

private data class ReflowKey(val widthDp: Int, val fontScale: Float, val dpi: Int, val weight: Int, val locales: String)

/**
 * 排完版、对账以前：宽度或者配置变了的，记下最上面那一条该放在哪儿（[Follower.keepTop]），参照清掉，这一帧走「第一次排版」。
 * 交回真时调的一方照第一次排版处理（[Follower.lastEdges] 已经空了）。
 */
internal fun Follower.reflowed(items: List<LazyListItemInfo>, width: Int): Boolean {
    val r = reflow
    if (!r.changed(width) || lastView <= 0) return false
    val t = System.nanoTime()
    // 变以前它的上沿离视口上沿多远（看着的，算上位移）；这一次配置变化里已经重排过的，照头一次记下的
    val h = r.held?.takeIf { t < r.heldUntil } ?: Reflow.Held(r.topKey, lastView - r.topEdge + shown.floatValue, r.topSize, r.topIndex)
    r.held = h
    r.heldUntil = t + REFLOW_HOLD_NS
    val k = h.key
    val now = k?.let { key -> items.firstOrNull { it.key == key } }
    val was = h.was
    keepTop = if (!follow && k != null) k to Reflow.keepAt(was, h.size, now?.size) else null
    keepIndex = if (keepTop != null) h.index else -1
    MotionTrace.frame { "R reflow w=$width follow=$follow key=${k.toString().takeLast(6)} was=${was.roundToInt()} keep=${keepTop?.second?.roundToInt()}" }
    stopMotion()
    // 跟着在底的：垫着的空白是照变以前的视口算的（不满一屏靠上的那一截、一轮在跑时垫的），作废，这一帧照新的视口重算（「第一次排版」那一支
    // 把不满一屏的垫到 basePad）；不然竖屏时垫的一整屏空白在横屏里把内容整个顶到视口上面去（h83 实测：短会话转横以后什么都看不见）。
    // 垫的那一行照 [frame] 的规矩换过去（padGoal 变了，pad 跟着、看着的那一截由 expectHidden 补）
    if (follow || padGoal < 0) padGoal = 0
    expectHidden = 0f
    expectShown = 0f
    carryTop = 0f
    carryLow = 0f
    lastEdges.clear()
    lastView = 0
    pinUntil = 0L
    pinMoving = null
    dragFrom = null
    return true
}

/** 记下这一帧最上面看得见的那一行（它的下沿在视口上沿以下：offset 是从视口下沿量到它的下沿）。 */
internal fun Follower.noteTop(items: List<LazyListItemInfo>, view: Int) {
    val r = reflow
    // 每一次排版都记（配置变化的几次重排期间也记：重排以后屏幕不动就不再排版，这时记下的就是重排以后的样子，下一次配置变化照它）；
    // 几次重排连着的那一会儿 [Follower.reflowed] 照 [Reflow.held]，不照这里
    val top = items.filter { it.key != Follower.PAD_KEY && it.offset < view }.maxByOrNull { it.index }
    r.topKey = top?.key
    r.topEdge = top?.edge() ?: 0f
    r.topSize = top?.size ?: 0
    r.topIndex = top?.index ?: -1
}

/** 一次配置变化里连着几次重排算一次：头一次以后这么久之内的重排照头一次记下的那一行放。 */
private const val REFLOW_HOLD_NS = 1_000_000_000L
