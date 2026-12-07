package io.github.miyu_agent.litemiyu.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.selectAll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.unit.dp
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.engine.NameForm

/**
 * 填预设名字的窗（新建、改名；终端按 `a`、在名字那一行按 `Enter` 开的那个）：标题是核心给的（「新建预设：名称」「名称」），改名的填好原名、全选；
 * 名字不合格时核心的话红字写在框下面（终端红字写在窗下面），窗不关。[extra] 画在框下面（新建时选以哪个自带的为底）。按钮照 M3 的对话框：
 * 「取消」在左、「确定」在右；交出去在等核心时「确定」原地转圈。名字的规矩由核心判断（去掉两头空白再查），应用不另查。
 */
@Composable
fun PresetNameDialog(form: NameForm, onSubmit: (String) -> Unit, onDismiss: () -> Unit, extra: (@Composable () -> Unit)? = null) {
    val field = rememberTextFieldState(form.value)
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        field.edit { selectAll() }
        focus.requestFocus()
    }
    fun submit() {
        if (!form.busy) onSubmit(field.text.toString())
    }
    AlertDialog(
        onDismissRequest = { if (!form.busy) onDismiss() },
        modifier = DialogTags,
        // 核心给的标题可能长（「基于「无功能」新建：名称」）：小一档的标题字、折行时两行排匀，不把「名称」拆在两行
        title = {
            Text(
                form.title,
                style = MaterialTheme.typography.titleLarge.copy(lineBreak = LineBreak.Heading),
                modifier = Modifier.testTag("name_title"),
            )
        },
        text = {
            Column {
                OutlinedTextField(
                    state = field,
                    lineLimits = TextFieldLineLimits.SingleLine,
                    isError = form.error != null,
                    supportingText = form.error?.let { e -> { Text(e, modifier = Modifier.testTag("name_error")) } },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    onKeyboardAction = { submit() },
                    modifier = Modifier.fillMaxWidth().focusRequester(focus).testTag("name_input"),
                )
                if (extra != null) {
                    Spacer(Modifier.height(8.dp))
                    extra()
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { submit() }, enabled = !form.busy, modifier = Modifier.testTag("name_ok")) {
                if (form.busy) {
                    CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.size(8.dp))
                }
                Text(stringResource(R.string.ok))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !form.busy, modifier = Modifier.testTag("name_cancel")) { Text(stringResource(R.string.cancel)) }
        },
    )
}
