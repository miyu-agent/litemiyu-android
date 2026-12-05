package io.github.miyu_agent.litemiyu.ui.chat

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.runtime.Composable
import androidx.compose.ui.MotionDurationScale
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.State
import androidx.compose.runtime.staticCompositionLocalOf
import kotlinx.coroutines.delay
import kotlin.coroutines.coroutineContext
import androidx.compose.ui.Alignment

/**
 * 新到的一行和同一刻收起的一段编成一个过渡（docs/02 第十一节第 3 条）：高度照一段收起的时长和曲线（[Tl.FOLD_MS]、[Tl.Ease]）从 0 长出来、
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
 * [on] 变真以后等一轮结束的过渡（一段收起 [Tl.FOLD_MS]、垫的空白收掉 [Follower.RELEASE_MS]）都停下来、再过 300 毫秒才交回真
 * （docs/02 第十一节第 6 条：问通知的提示不和收起抢着动；跟着动画时长系数）；[on] 变假当场交回假。
 * 切到这个会话的那一帧 [on] 就是真的（一轮早就结束了）：直接交回真，不等。
 */
@Composable
fun rememberSettled(on: Boolean): Boolean {
    val opened = LocalJustOpened.current
    var ok by remember(on) { mutableStateOf(opened.value) }
    LaunchedEffect(on) {
        if (!on || ok) return@LaunchedEffect
        val scale = coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f
        delay(((Tl.FOLD_MS + Follower.RELEASE_MS + 300) * scale).toLong())
        ok = true
    }
    return on && ok
}

/** 对话页上这个会话刚画出来的那一帧为真（ChatScreen 给）：这时候在的东西直接到位，不当成新到的。 */
val LocalJustOpened = staticCompositionLocalOf<State<Boolean>> { mutableStateOf(false) }

/** 这个会话刚画出来的那一帧（切过来、载入、从别的页面回来）为真，下一帧变假：等过渡停下才出来的提示这时直接出来（[rememberSettled]）。 */
@Composable
fun rememberJustOpened(sessionId: String?): State<Boolean> {
    val opened = remember(sessionId) { mutableStateOf(true) }
    LaunchedEffect(sessionId) {
        withFrameNanos { }
        opened.value = false
    }
    return opened
}
