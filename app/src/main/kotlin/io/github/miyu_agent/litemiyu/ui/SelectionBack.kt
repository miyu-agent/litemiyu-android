package io.github.miyu_agent.litemiyu.ui

import android.view.ActionMode
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalFocusManager

/**
 * 选了字以后按返回键先收起选区（Android 上所有应用都是这样），再按才是原来返回键该做的事。
 *
 * 为什么要自己做：Compose 的 `SelectionContainer`、输入框的选区都不接返回键；系统的返回键现在走预测性返回（`OnBackInvokedCallback`），
 * 选区上方浮着的复制、全选条（浮动的 `ActionMode`）也不再先拿到它，于是返回键落到应用自己的返回处理，在对话页上就是退出应用
 * （帮手一百零九实测、本帮手在模拟器上复现）。选区本身没有公开的状态可读，但选区在时 Compose 一定开着那条浮动的 `ActionMode`，
 * 窗口的回调（`Activity.onActionModeStarted`、`onActionModeFinished`）会告诉我们：记下现在开着的那一条，有的时候才登记一个返回处理，
 * 把它关掉、再让焦点离开（选字区丢了焦点就放掉选区，输入框丢了焦点选区也收起）。
 *
 * 返回处理的先后是登记的先后（后登记的先拿到）：这一个只在有选区时才进组合，所以总是比页面、面板、抽屉自己的后登记，永远排在最前面；
 * 选区收起来它就退出组合。
 */
class ModeTracker<T : Any> {
    /** 现在开着的那一条（没有就是 null）；给界面读的状态。 */
    var current by mutableStateOf<T?>(null)
        private set

    fun started(mode: T) {
        current = mode
    }

    /** 新的一条出来时旧的可能还在收：只有收的就是现在这一条才算没有。 */
    fun finished(mode: T) {
        if (current === mode) current = null
    }
}

/** 窗口里开着的浮动工具条（复制、全选）；[MainActivity] 在窗口的回调里喂它。 */
class ActionModes {
    internal val tracker = ModeTracker<ActionMode>()
    fun started(mode: ActionMode) = tracker.started(mode)
    fun finished(mode: ActionMode) = tracker.finished(mode)
}

/** 选区在时（浮动工具条开着）登记一个返回处理，放在应用的最外层、App 之后。 */
@Composable
fun SelectionBack(modes: ActionModes) {
    // 只有这一小块读状态：选区出现、消失只重组它，不带着整个应用重组
    val mode = modes.tracker.current ?: return
    val focus = LocalFocusManager.current
    BackHandler {
        mode.finish()
        focus.clearFocus()
    }
}
