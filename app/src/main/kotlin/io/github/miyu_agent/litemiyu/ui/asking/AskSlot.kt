package io.github.miyu_agent.litemiyu.ui.asking

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.EaseIn
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import io.github.miyu_agent.litemiyu.engine.Pending
import io.github.miyu_agent.litemiyu.ui.Motion
import io.github.miyu_agent.litemiyu.ui.chat.DockMotion
import io.github.miyu_agent.litemiyu.ui.chat.MotionTrace

/**
 * 输入区那一格（miyu-web `composer.js` 的 `takeover`）：有在等人回答的提问时换成抽屉 [drawer]，没有时是输入区 [composer]。
 * 换的时候这一格的高度从原来的缓到新的（220 ms，曲线 `cubic-bezier(0.2, 0, 0, 1)`），里面的东西贴着下沿：打开时上沿往上长、
 * 把抽屉从上面露出来，抽屉的字淡入（`--motion-in` 160 ms）；收的时候抽屉留着、框收到一半多才淡掉（miyu-web 的 ghost：
 * 2026-10-20 主人说收起会弹）。系统「移除动画」时直接换。
 * 换的那一段这一格还要再长多少、再收多少记给跟随器（[DockMotion]，同输入框上面那一叠里的 [io.github.miyu_agent.litemiyu.ui.chat.Unfold]）：
 * 键盘开着时抽屉出来，键盘收、抽屉长是同一段，正文照变完以后的视口走，不先跟着键盘落、再被抽屉顶回去（docs/02 第十一节第 19 条）。
 */
@Composable
fun AskSlot(pending: Pending?, composer: @Composable () -> Unit, drawer: @Composable (Pending) -> Unit, modifier: Modifier = Modifier) {
    val motion = Motion.on()
    val owner = remember { Any() }
    // 两样各自排出来多高（换上来的那一样就是这一格要走到的高）
    val full = remember { HashMap<Any?, Int>() }
    DisposableEffect(owner) { onDispose { DockMotion.gone(owner) } }
    val target = pending?.id
    AnimatedContent(
        targetState = pending,
        modifier = modifier.layout { m, c ->
            val p = m.measure(c)
            val to = full[target]
            DockMotion.setGrowing(owner, if (to != null) to - p.height else 0)
            DockMotion.set(owner, if (to != null) p.height - to else 0)
            if (to != p.height) MotionTrace.frame { "AS h=${p.height} to=$to" }
            if (to == p.height) full.keys.retainAll(setOf(target))
            layout(p.width, p.height) { p.place(0, 0) }
        },
        contentKey = { it?.id },
        contentAlignment = Alignment.BottomCenter,
        transitionSpec = {
            if (!motion) {
                EnterTransition.None togetherWith ExitTransition.None
            } else if (targetState != null) {
                fadeIn(tween(FADE_IN_MS)) togetherWith ExitTransition.None using SizeTransform(clip = true) { _, _ -> tween(TAKEOVER_MS, easing = Grow) }
            } else {
                // 收的时候留着的抽屉画在上面（输入区在它底下先出来）
                (
                    EnterTransition.None togetherWith fadeOut(tween(TAKEOVER_MS - GHOST_HOLD_MS, delayMillis = GHOST_HOLD_MS, easing = EaseIn)) using
                        SizeTransform(clip = true) { _, _ -> tween(TAKEOVER_MS, easing = Grow) }
                ).apply { targetContentZIndex = -1f }
            }
        },
        label = "asking",
    ) { p ->
        Box(Modifier.layout { m, c ->
            val q = m.measure(c)
            full[p?.id] = q.height
            layout(q.width, q.height) { q.place(0, 0) }
        }) { if (p == null) composer() else drawer(p) }
    }
}

/** miyu-web `--takeover-ms`。 */
private const val TAKEOVER_MS = 220

/** miyu-web `--motion-in`。 */
private const val FADE_IN_MS = 160

/** 收的时候抽屉先留着这么久再淡（miyu-web 的 ghost 到 55% 才开始淡）。 */
private const val GHOST_HOLD_MS = 121

private val Grow = CubicBezierEasing(0.2f, 0f, 0f, 1f)
