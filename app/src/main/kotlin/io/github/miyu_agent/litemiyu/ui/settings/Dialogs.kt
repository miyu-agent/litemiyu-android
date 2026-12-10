package io.github.miyu_agent.litemiyu.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.unit.dp
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.ui.chat.SmallStyle
import io.github.miyu_agent.litemiyu.ui.markdown.BodyStyle
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm

/** 删一家之前问一句；「同时删除保存的密钥」默认勾上（别家还在用这把密钥时核心不删）。 */
@Composable
fun RemoveDialog(name: String, onConfirm: (forgetKey: Boolean) -> Unit, onDismiss: () -> Unit, usedBy: List<String> = emptyList()) {
    var forget by rememberSaveable { mutableStateOf(true) }
    val c = LocalLm.current
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = DialogTags,
        title = { Text(stringResource(R.string.remove_ask, name)) },
        text = {
            Column {
                // 默认模型指着这一家的：删了一起清掉（同删模型那一句，终端 confirm[2] 说的是「标记为失效」，应用连带清掉，字改了）
                if (usedBy.isNotEmpty()) {
                    Text(stringResource(R.string.model_remove_used, usedBy.joinToString(stringResource(R.string.list_sep))), color = c.text, style = BodyStyle,
                        modifier = Modifier.padding(bottom = 8.dp).testTag("remove_used"))
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.heightIn(min = 48.dp).clickable { forget = !forget }.testTag("forget_key"),
                ) {
                    Checkbox(checked = forget, onCheckedChange = { forget = it })
                    Text(stringResource(R.string.forget_key), color = c.text, style = BodyStyle)
                }
                Text(stringResource(R.string.forget_key_note), color = c.dim, style = SmallStyle)
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(forget) }, modifier = Modifier.testTag("confirm_remove")) {
                Text(stringResource(R.string.remove), color = c.error)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/**
 * 一个要人点头的问题（恢复内置的提示词、放弃没保存的改动）。按钮照 Material 3：都靠右，「取消」在左、确认在右（docs/02 第四节
 * 「按钮的位置」第 5 条）；[danger] 为真（确认的是删除、停止、放弃这类收不回来的事）时确认的字用错误色。
 */
@Composable
fun AskDialog(
    title: String,
    text: String?,
    confirm: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    dismiss: String? = null,
    danger: Boolean = false,
) {
    val c = LocalLm.current
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = DialogTags,
        title = { Text(title) },
        text = text?.let { { Text(it) } },
        confirmButton = {
            TextButton(onClick = onConfirm, modifier = Modifier.testTag("confirm")) {
                if (danger) Text(confirm, color = c.error) else Text(confirm)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.testTag("dismiss")) { Text(dismiss ?: stringResource(R.string.cancel)) }
        },
    )
}

/**
 * 对话框是另一个窗口，App 根上的 testTagsAsResourceId 管不到：对话框自己再开一次（测试脚本照 resource-id 点按钮）。
 */
val DialogTags: Modifier = Modifier.semantics { testTagsAsResourceId = true }
