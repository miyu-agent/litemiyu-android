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
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import io.github.miyu_agent.litemiyu.engine.Pending
import io.github.miyu_agent.litemiyu.ui.Motion

/**
 * 输入区那一格（miyu-web `composer.js` 的 `takeover`）：有在等人回答的确认、提问时换成抽屉 [drawer]，没有时是输入区 [composer]。
 * 换的时候这一格的高度从原来的缓到新的（220 ms，曲线 `cubic-bezier(0.2, 0, 0, 1)`），里面的东西贴着下沿：打开时上沿往上长、
 * 把抽屉从上面露出来，抽屉的字淡入（`--motion-in` 160 ms）；收的时候抽屉留着、框收到一半多才淡掉（miyu-web 的 ghost：
 * 2026-10-20 主人说收起会弹）。系统「移除动画」时直接换。
 */
@Composable
fun AskSlot(pending: Pending?, composer: @Composable () -> Unit, drawer: @Composable (Pending) -> Unit) {
    val motion = Motion.on()
    AnimatedContent(
        targetState = pending,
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
    ) { p -> if (p == null) composer() else drawer(p) }
}

/** miyu-web `--takeover-ms`。 */
private const val TAKEOVER_MS = 220

/** miyu-web `--motion-in`。 */
private const val FADE_IN_MS = 160

/** 收的时候抽屉先留着这么久再淡（miyu-web 的 ghost 到 55% 才开始淡）。 */
private const val GHOST_HOLD_MS = 121

private val Grow = CubicBezierEasing(0.2f, 0f, 0f, 1f)
