package io.github.miyu_agent.litemiyu.ui.chat

import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import kotlin.math.max

/**
 * 点了收起那一行、一步那一行：在展开、收起的动画里钉住被点的这一行（miyu-web `follow.js` 的 `toggled`：内容往下长，被点的那一行
 * 不动）。钉的事由列表的位置唯一的主人 [Follower] 做（[Follower.pinFor]）：被点的那一行上面的都不动，照最上面那一行钉；跟着最新的、
 * 在底下的先拿底下垫的空白，不满一屏的往下长、往上收，上面一个像素不动。原来这里自己滚列表（第二个主人）：垫着空白时把列表滚离了
 * 底，钉完被当成人翻上去了（h49）。
 */
class Pinner(val follower: Follower) {
    /** [moving]：展开、收起的那个过渡（[MutableTransitionState]）还没走完；钉到它走完（[PinHold]）。 */
    fun pin(moving: MutableTransitionState<Boolean>) {
        follower.pinFor(Tl.FOLD_MS + 200L) { !moving.isIdle }
    }
}

val LocalPinner = staticCompositionLocalOf<Pinner?> { null }

/** 被点的那一行：[pin] 告诉列表钉住，钉到 [moving] 这个过渡走完。 */
class PinTarget(private val pinner: Pinner?) {
    fun pin(moving: MutableTransitionState<Boolean>) {
        pinner?.pin(moving)
    }
}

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
