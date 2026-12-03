package io.github.miyu_agent.litemiyu.ui

import android.provider.Settings
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext

/**
 * 动画的总开关和时长（docs/02 第七节第 8 条：过渡短，150～250 毫秒；尊重系统的「移除动画」）。
 * 系统设置里「移除动画」（开发者选项里动画时长缩放为 0 也一样）时 [on] 是假：出字的淡入、发送的过渡、面板和页面的过渡都直接到位。
 */
object Motion {
    /** 短的过渡（面板、页面、气泡）。 */
    const val SHORT = 220

    /** 出字的淡入。 */
    const val FADE_TEXT = 180

    /** 系统的「移除动画」没开。读一次（打开页面时）；改了设置回到应用时页面重建会重读。 */
    @Composable
    fun on(): Boolean {
        val context = LocalContext.current
        return remember(context) {
            Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f
        }
    }

    /** [on] 时是 [ms] 毫秒的缓动，否则直接到位。 */
    fun <T> spec(on: Boolean, ms: Int = SHORT): FiniteAnimationSpec<T> = if (on) tween(ms, easing = FastOutSlowInEasing) else snap()
}
