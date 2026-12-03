package io.github.miyu_agent.litemiyu.ui.chat

import androidx.compose.animation.core.Animatable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import io.github.miyu_agent.litemiyu.ui.Motion

/**
 * 消息发出的过渡（docs/02 第七节第 8 条）：刚发出去的那一句（[enter] 为真，包括排队的那句轮到它发出去时）从下面输入框、
 * 发送键那一角升上来、淡入、从略小长到原大，[Motion.SHORT] 毫秒。只动 graphicsLayer（平移、缩放、透明度），不重排。
 * 载入的历史、翻回来重新画的旧消息 [enter] 是假，不动。系统「移除动画」时不动。
 */
@Composable
fun Modifier.sentEnter(enter: Boolean): Modifier {
    val on = Motion.on()
    val progress = remember { Animatable(if (enter && on) 0f else 1f) }
    LaunchedEffect(progress) { if (progress.value < 1f) progress.animateTo(1f, Motion.spec(on)) }
    val rise = with(LocalDensity.current) { 28.dp.toPx() }
    return graphicsLayer {
        val p = progress.value
        alpha = p
        translationY = (1f - p) * rise
        val s = 0.92f + 0.08f * p
        scaleX = s
        scaleY = s
        transformOrigin = TransformOrigin(1f, 1f)
    }
}
