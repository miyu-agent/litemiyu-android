package io.github.miyu_agent.litemiyu.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback

/**
 * 按钮和操作的触感（docs/02 第七节第 8 条）：都是平台的 HapticFeedback（View.performHapticFeedback），不拿震动的权限；
 * 系统设置里关了「触摸反馈」的，系统自己不震。都是轻的：
 * [tick] 选中、切换（模型、配色、开关），[press] 发送、停止、撤回、立即发送这类按下去就生效的，[longPress] 长按。
 */
class Haptics(private val h: HapticFeedback) {
    fun tick() = h.performHapticFeedback(HapticFeedbackType.SegmentTick)

    fun press() = h.performHapticFeedback(HapticFeedbackType.VirtualKey)

    fun toggle(on: Boolean) = h.performHapticFeedback(if (on) HapticFeedbackType.ToggleOn else HapticFeedbackType.ToggleOff)

    fun longPress() = h.performHapticFeedback(HapticFeedbackType.LongPress)

    companion object {
        @Composable
        fun current(): Haptics {
            val h = LocalHapticFeedback.current
            return remember(h) { Haptics(h) }
        }
    }
}
