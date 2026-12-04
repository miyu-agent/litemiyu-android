package io.github.miyu_agent.litemiyu.ui.chat

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer

/**
 * 新来的一行只淡入一次（miyu-web `.tl-step.is-new` 的 `tl-fadein`，docs/02 第十一节第 7 条）：只改图层的透明度，在画的那一步读；
 * 不管大小、不管位置。[fresh] 只在第一次组合时看（之后变了也不重放）。
 *
 * 原来用 `AnimatedVisibility(enter = fadeIn)`：它在进场的过渡没走完时把里面的大小变化也用弹簧慢慢跟（没有 expand 也一样），
 * 在想的那一步刚出来、窗口一行一行长高时，这一步的框跟不上里面的字，头那一行每来一行就被顶上去 63 像素再滑回来，看着一闪一闪
 * （帮手五十六逐帧量到的，logs/trace-before-f1.txt）。[tracing] 为真时把在不在走记进 [ThinkTrace]。
 */
@Composable
fun Modifier.fadeOnce(fresh: Boolean, ms: Int = Tl.FADE_MS, tracing: Boolean = false): Modifier {
    val still = reducedMotion()
    val alpha = remember { Animatable(if (fresh && !still) 0f else 1f) }
    LaunchedEffect(alpha) { if (alpha.value < 1f) alpha.animateTo(1f, tween(ms, easing = Tl.Ease)) }
    if (tracing && MotionTrace.on) ThinkTrace.fading = alpha.isRunning
    return graphicsLayer { this.alpha = alpha.value }
}
