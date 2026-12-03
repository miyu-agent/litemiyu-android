package io.github.miyu_agent.litemiyu.ui.asking

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.engine.AskTimer
import io.github.miyu_agent.litemiyu.engine.Pending
import io.github.miyu_agent.litemiyu.ui.settings.AskDialog
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm
import kotlinx.coroutines.delay

/**
 * 确认和提问的抽屉（miyu-web `packages/asking`、LiteMiyu 终端的抽屉）：占着输入框的位置（对话页在这时不画输入框、加号、发送键），
 * 正文往上让、不被盖住。「取消」和返回键先问一句，确认了是停止这一轮（同 miyu-web：取消是打断这一轮；[onStop]）；
 * 在写字时返回键先退出编辑（写的字留着）。[timeoutSec] 是核心配置的确认等多久（倒计时用，没取到的 null）。
 */
@Composable
fun AskingDrawer(
    p: Pending,
    timeoutSec: Long?,
    onQuestion: (id: Any, content: Map<String, Any>) -> Unit,
    onPermission: (id: Any, optionId: String) -> Unit,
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
        is Pending.Permission -> ApprovalDrawer(p, timeoutSec, onPick = { onPermission(p.id, it) }, onCancel = cancel)
    }
    if (asking) {
        AskDialog(
            title = stringResource(R.string.ask_stop_title),
            text = stringResource(if (p is Pending.Question) R.string.ask_stop_question else R.string.ask_stop_approval),
            confirm = stringResource(R.string.ask_stop),
            dismiss = stringResource(R.string.ask_keep),
            onConfirm = {
                asking = false
                onStop()
            },
            onDismiss = { asking = false },
        )
    }
}

/**
 * 确认一步操作（终端的确认框、miyu-web 的确认）：这一步要做的事（粗）、倒计时（「4:56 后自动拒绝」，一秒换一次字）、完整的命令
 * （等宽、能滚）、核心给的选项各一行（编号 + 核心给的字），点了就定。核心的 `hazard` 是代码（现在只有 `agent`），不画。
 */
@Composable
private fun ApprovalDrawer(p: Pending.Permission, timeoutSec: Long?, onPick: (String) -> Unit, onCancel: () -> Unit) {
    val c = LocalLm.current
    var now by remember(p.id) { mutableLongStateOf(System.currentTimeMillis()) }
    val left = AskTimer.left(p.arrivedAt, timeoutSec, now)
    if (left != null) {
        LaunchedEffect(p.id, timeoutSec) {
            while (true) {
                delay(1000 - System.currentTimeMillis() % 1000)
                now = System.currentTimeMillis()
            }
        }
    }
    DrawerFrame(foot = { QuietButton(stringResource(R.string.ask_cancel), "ask_cancel", onCancel) }) {
        Text(
            p.title.ifBlank { stringResource(R.string.ask_exec_untitled) },
            style = AskLook.Question,
            color = c.text,
            modifier = Modifier.padding(horizontal = 8.dp).testTag("ask_question"),
        )
        if (left != null) {
            Text(
                stringResource(R.string.ask_auto_deny, left),
                style = AskLook.Small,
                color = c.dim,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp).testTag("ask_timer"),
            )
        }
        p.command?.let { cmd ->
            Spacer(Modifier.size(8.dp))
            androidx.compose.foundation.layout.Box(Modifier.padding(horizontal = 8.dp)) {
                CodeBlock(cmd.lines().joinToString("\n") { "$ $it" }, c.text, 160, "ask_command")
            }
        }
        Spacer(Modifier.size(8.dp))
        p.options.forEachIndexed { i, o ->
            OptionRow(tag = "perm_${o.id}", selected = false, onClick = { onPick(o.id) }, mark = { NumBox(i + 1, false) }) {
                OptionLabel(o.name, null)
            }
        }
    }
}
