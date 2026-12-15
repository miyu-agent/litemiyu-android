package io.github.miyu_agent.litemiyu.ui.chat

import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInWindow
import kotlin.math.max
import kotlin.math.min

/**
 * 点了收起那一行、一步那一行：在展开、收起的动画里钉住被点的这一行（miyu-web `follow.js` 的 `toggled`：内容往下长，被点的那一行
 * 不动）。钉的事由列表的位置唯一的主人 [Follower] 做（[Follower.pinFor]）：被点的那一行上面的都不动，照最上面那一行钉；跟着最新的、
 * 在底下的先拿底下垫的空白，不满一屏的往下长、往上收，上面一个像素不动。原来这里自己滚列表（第二个主人）：垫着空白时把列表滚离了
 * 底，钉完被当成人翻上去了（h49）。
 */
class Pinner(val follower: Follower) {
    /**
     * [moving]：展开、收起的那个过渡（[MutableTransitionState]）还没走完；钉到它走完（[PinHold]）。没有过渡、一下换过去的（到点交进来的那一行、
     * 收尾行的用量明细）给 null，钉一段收起的时长。[rowTop] 是被点的那一行这时在窗口里的上沿（不知道的 null）：它在视口上面（点的是铺开的全文、
     * 细节的下半截）时收起的那几帧先让它落到视口上沿（[PinLand]）。
     */
    fun pin(moving: MutableTransitionState<Boolean>?, rowTop: Float? = null) {
        val drop = PinLand.above(rowTop, follower.viewTop, follower.pinMarginPx)
        follower.pinFor(Tl.FOLD_MS + 200L, drop, moving?.let { m -> { !m.isIdle } })
    }
}

val LocalPinner = staticCompositionLocalOf<Pinner?> { null }

/** 被点的那一行：[pin] 告诉列表钉住，钉到 [moving] 这个过渡走完。那一行用 [pinRow] 修饰的，点的时候照它在屏幕上的位置（[PinLand]）。 */
class PinTarget(private val pinner: Pinner?) {
    internal var row: LayoutCoordinates? = null

    fun pin(moving: MutableTransitionState<Boolean>?) {
        val top = row?.takeIf { it.isAttached }?.positionInWindow()?.y
        pinner?.pin(moving, top)
    }
}

/** 被点的那一行：记下它的位置（只记引用，点的时候才量），收起时照它落（[PinLand]）。 */
fun Modifier.pinRow(target: PinTarget): Modifier = onPlaced { target.row = it }

@Composable
fun rememberPinTarget(): PinTarget {
    val pinner = LocalPinner.current
    return remember(pinner) { PinTarget(pinner) }
}

/**
 * 钉到什么时候（docs/02 第十一节第 4 条）：至少到点的那一刻起 [Follower.pinFor] 给的时长，展开、收起的过渡还在走就一直钉，走完以后再钉
 * [tail] 那么久（过渡走完的那一帧排的是最后一截高度，那一帧也要照钉的算）。原来只照点的那一刻算死 580 毫秒：机器忙时点完以后第一帧
 * （展开的内容第一次组合）卡了 460 毫秒，过渡才开始走，钉先完了，剩下的 792 像素被当成「钉着、照最底下那一行」往上长，被点的那一行
 * 一下往上 792（帮手一百实测、帮手一百一十二读日志查清）。[cap] 是兜底：过渡的那一块离开了组合、永远不 idle 的，到它为止。
 */
internal object PinHold {
    /** 这一次对账以后钉到哪一刻（纳秒）：[until] 原来到哪，[now] 现在，[moving] 过渡这一刻在不在走，[wasMoving] 上一次对账时在不在走。 */
    fun until(now: Long, until: Long, cap: Long, moving: Boolean, wasMoving: Boolean, tail: Long): Long =
        if ((moving || wasMoving) && now < cap) max(until, now + tail) else until
}

/**
 * 收起以后不留空白、视口落在收起的那一项上（docs/02 第十一节第 4 条；帮手一百五十七，项目主人：「展开的内容，例如思考内容，高度很高很长之后
 * 收起的时候不会收起空白」）。原来照最上面那一行钉：铺开的思考有几屏高、滑到末尾点全文收起时，最上面那一行就是这一段自己，它的上沿在视口上面
 * 一万多像素，照它钉等于把收起以后的那一行和下面的回答都钉在视口上面，底下垫成一整屏空白（正式版 2026.12.2 就这样，模拟器实测）。
 * 现在：被点的那一行在屏幕上的照旧不动；在视口上面的，收起的那几帧上面收矮的先不补，让它落到视口上沿（留 [Follower.pinMarginPx]，不被顶上钉着的
 * 那句话盖住），落够了剩下的照旧钉。钉完以后没在跑的，收起留下的空白照第 2 条「没在跑的时候底下变矮了」收掉（`release`），一轮在跑的留着等
 * 接下来的字填（同网页 `follow.js`）。
 */
internal object PinLand {
    data class Take(val pin: Float, val left: Float)

    /** 被点的那一行（上沿在窗口里的 [rowTop]）在视口上沿 [viewTop] 再留 [margin] 以上多少；在下面的、不知道的是 0。 */
    fun above(rowTop: Float?, viewTop: Float, margin: Float): Float = if (rowTop == null) 0f else max(0f, viewTop + margin - rowTop)

    /**
     * 这一帧最上面那一行挪了 [m]（倒着排的边：负的是上面收矮了、往下落），还能让它落 [left]：落的那一截不补，剩下的 [Take.pin] 照旧钉。
     * 变高的（点开）不动。
     */
    fun take(m: Float, left: Float): Take {
        if (m >= 0f || left <= 0f) return Take(m, left)
        val d = min(left, -m)
        return Take(m + d, left - d)
    }

    /** 钉完：没在跑、垫着的 [padGoal] 比最老的那一行靠上要垫的 [basePad] 多（收起留下的空白）、不是重做记着位置的（[kept]），收掉。 */
    fun releaseAfter(running: Boolean, padGoal: Int, basePad: Int, kept: Boolean): Boolean = !running && !kept && padGoal > basePad
}
