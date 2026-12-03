package io.github.miyu_agent.litemiyu.ui.chat

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.runtime.Composable
import androidx.compose.ui.MotionDurationScale
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import kotlin.coroutines.coroutineContext
import androidx.compose.ui.Alignment

/**
 * 新到的一行和同一刻收起的一段编成一个过渡（docs/02 第十节第 3 条）：高度照一段收起的时长和曲线（[Tl.FOLD_MS]、[Tl.Ease]）从 0 长出来、
 * 带淡入（[animate] 为真时；载入的历史直接是全高），和收起同一帧开始，几样的净高度变化是同一条曲线，看着只动一次。用在一轮结束时插进来的「一轮下面那一行」。
 */
@Composable
fun FoldIn(name: String, animate: Boolean, content: @Composable () -> Unit) {
    // 第一次画的时候定：这一次新到的才长出来；之后重组（animate 变假）照旧是同一个过渡，不中途换掉
    val shown = remember { MutableTransitionState(!animate).apply { targetState = true } }
    val ms = if (reducedMotion()) 0 else Tl.FOLD_MS
    TraceTransition(name, "$name 的高度", shown)
    AnimatedVisibility(shown, enter = expandVertically(tween(ms, easing = Tl.Ease), expandFrom = Alignment.Top) + fadeIn(tween(ms, easing = Tl.Ease))) {
        content()
    }
}

/**
 * 等一轮结束的过渡（一段收起 [Tl.FOLD_MS]、垫的空白收掉 [Follower.RELEASE_MS]）都停下来，再等 300 毫秒才放出 [content]
 * （docs/02 第十节第 3 条：问通知的提示不和收起抢着动）。动画时长的系数照系统的设置。
 */
@Composable
fun AfterSettle(content: @Composable () -> Unit) {
    var ok by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        val scale = coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f
        delay(((Tl.FOLD_MS + Follower.RELEASE_MS + 300) * scale).toLong())
        ok = true
    }
    if (ok) content()
}
