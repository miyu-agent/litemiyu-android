package io.github.miyu_agent.litemiyu.ui.markdown

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.ScrollableDefaults
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.LayoutDirection

/**
 * 整块（带底色的那一块：留白、语言那一行、复制键旁边）都能横着拖 [state]，和里面字那一层的 `horizontalScroll` 共用同一个状态、同一个方向
 * （[ScrollableDefaults.reverseDirection]，同 `horizontalScroll` 自己算的）。手指落在字上时里面那一层先收到、先吃，这一层看见已经被吃了就不动；
 * 落在留白上时只有这一层。滚到头了剩下的照常经嵌套滚动交给外面（右侧边栏、会话列表，`ui/SwipeHandoff.kt`）。
 */
internal fun Modifier.panelScroll(state: ScrollState, direction: LayoutDirection): Modifier =
    scrollable(state, Orientation.Horizontal, reverseDirection = ScrollableDefaults.reverseDirection(direction, Orientation.Horizontal, false))
