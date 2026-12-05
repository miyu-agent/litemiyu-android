package io.github.miyu_agent.litemiyu.ui.asking

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.engine.Pending
import io.github.miyu_agent.litemiyu.ui.settings.AskDialog

/**
 * 提问的抽屉（miyu-web `packages/asking`、LiteMiyu 终端的抽屉；核心 2026-12-05 起不再问人确认，确认的那一种去掉了）：
 * 占着输入框的位置（对话页在这时不画输入框、加号、发送键），正文往上让、不被盖住。「取消」和返回键先问一句，确认了是停止这一轮（同 miyu-web：取消是打断这一轮；[onStop]）；
 * 在写字时返回键先退出编辑（写的字留着）。
 */
@Composable
fun AskingDrawer(
    p: Pending,
    onQuestion: (id: Any, content: Map<String, Any>) -> Unit,
    onStop: () -> Unit,
    backEnabled: Boolean = true,
) {
    var asking by remember(p.id) { mutableStateOf(false) }
    var editing by remember(p.id) { mutableStateOf<Edit?>(null) }
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    BackHandler(enabled = backEnabled) {
        if (editing != null) {
            editing = null
            focus.clearFocus()
            keyboard?.hide()
        } else {
            asking = true
        }
    }
    val cancel: () -> Unit = {
        focus.clearFocus()
        keyboard?.hide()
        asking = true
    }
    when (p) {
        is Pending.Question -> QuestionDrawer(p, editing, { editing = it }, onSubmit = { onQuestion(p.id, it) }, onCancel = cancel)
    }
    if (asking) {
        AskDialog(
            title = stringResource(R.string.ask_stop_title),
            text = stringResource(R.string.ask_stop_question),
            confirm = stringResource(R.string.ask_stop),
            danger = true,
            dismiss = stringResource(R.string.ask_keep),
            onConfirm = {
                asking = false
                onStop()
            },
            onDismiss = { asking = false },
        )
    }
}
