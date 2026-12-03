package io.github.miyu_agent.litemiyu.ui.chat

import androidx.compose.animation.core.Animatable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import io.github.miyu_agent.litemiyu.ui.Motion

/**
 * 消息发出的过渡（docs/02 第七节第 8 条、第十一节）：刚发出去的那一句（[enter] 为真，包括排队的那句轮到它发出去时）淡入，[Motion.SHORT] 毫秒。
 * 它往上升是列表的跟随器（[Follower]）做的：这一句排在最底下，看着的位置从输入框下面滑上来；这里不再自己升、不缩放（原来自己升 28 dp，
 * 和列表的移动叠在同一句话上）。只动透明度。载入的历史、翻回来重新画的旧消息 [enter] 是假，不动。系统「移除动画」时不动。
 */
@Composable
fun Modifier.sentEnter(enter: Boolean): Modifier {
    val on = Motion.on()
    val progress = remember { Animatable(if (enter && on) 0f else 1f) }
    LaunchedEffect(progress) { if (progress.value < 1f) progress.animateTo(1f, Motion.spec(on)) }
    return graphicsLayer { alpha = progress.value }
}
