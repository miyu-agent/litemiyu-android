package io.github.miyu_agent.litemiyu.ui.chat

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import kotlin.math.abs

/**
 * 点了收起那一行、一步那一行：在展开、收起的动画里钉住被点的这一行（miyu-web `follow.js` 的 `tl-toggle`：内容往下长，被点的那一行
 * 不动）。对话列表是倒着排的（贴着底部），不钉的话展开的内容会把那一行往上顶出屏幕。
 *
 * 做法：点的时候记下那一行在屏幕上的位置；动画里每一次排完版（这一行的位置报上来时，还没画），差多少就让列表滚多少。列表滚动
 * 是当场重排的，所以画出来的那一帧里这一行已经回到原处，不会一帧在别处、下一帧再拉回来。列表滚不动了（内容不够一屏）的就不钉。
 */
class Pinner(val follower: Follower) {
    private val state: LazyListState get() = follower.state

    private var target: PinTarget? = null
    private var y0 = 0f
    private var until = 0L

    fun pin(t: PinTarget) {
        val y = t.get()?.positionInRoot()?.y ?: return
        target = t
        y0 = y
        until = System.nanoTime() + (Tl.FOLD_MS + 200) * 1_000_000L
        follower.pinFor(Tl.FOLD_MS + 200L)
    }

    internal fun moved(t: PinTarget, c: LayoutCoordinates) {
        if (target !== t) return
        if (System.nanoTime() > until) {
            target = null
            return
        }
        val d = c.positionInRoot().y - y0
        // 倒着排的列表：往前滚（正的）是内容往下走
        if (abs(d) > 0.5f) state.dispatchRawDelta(-d)
    }
}

val LocalPinner = staticCompositionLocalOf<Pinner?> { null }

/** 一行在哪：给 [Pinner.pin] 用，挪了的时候告诉钉着它的 [Pinner]。 */
class PinTarget(private val pinner: Pinner?) {
    private var coords: LayoutCoordinates? = null
    val modifier: Modifier = Modifier.onGloballyPositioned {
        coords = it
        pinner?.moved(this, it)
    }

    fun get(): LayoutCoordinates? = coords?.takeIf { it.isAttached }
    fun pin() {
        pinner?.pin(this)
    }
}

@Composable
fun rememberPinTarget(): PinTarget {
    val pinner = LocalPinner.current
    return remember(pinner) { PinTarget(pinner) }
}
