package io.github.miyu_agent.litemiyu.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.AlertDialog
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
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.acp.SettingItem
import io.github.miyu_agent.litemiyu.acp.SettingKind
import io.github.miyu_agent.litemiyu.ui.chat.SmallStyle
import io.github.miyu_agent.litemiyu.ui.markdown.BodyStyle
import io.github.miyu_agent.litemiyu.ui.markdown.MonoStyle
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm

/**
 * 改一项的框（单选的不在这里：设置那一行贴着值弹菜单，[ChoiceMenu]）：`int` 是数字（写出范围），`duration` 是文字加格式提示（写出范围），`text`、
 * `multiline` 是一行、多行的字（写出最长多少字）。填的对不对由核心判断：`int` 填的不是数字时照原样交给核心，由核心说哪里不对。
 * [onDone] 拿到要交给 `settings/set` 的值；文字清空了交 null（恢复默认，同终端里清空一项）。
 */
@Composable
fun SettingEditor(item: SettingItem, onDone: (Any?) -> Unit, onDismiss: () -> Unit) {
    val c = LocalLm.current
    val initial = item.value?.toString().orEmpty()
    // 光标放在末尾：改数字、改时长时直接删改。
    val field = rememberTextFieldState(initial, TextRange(initial.length))
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    val multiline = item.kind == SettingKind.MULTILINE
    val number = item.kind == SettingKind.INT
    val hint = when (item.kind) {
        SettingKind.INT -> if (item.min != null && item.max != null) stringResource(R.string.range_int, item.min, item.max) else null
        SettingKind.DURATION -> stringResource(
            R.string.duration_format,
            item.min?.let(::seconds) ?: "—",
            item.max?.let(::seconds) ?: "—",
        )
        else -> item.maxLength?.let { stringResource(R.string.max_length, it) }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = DialogTags,
        title = { Text(item.label) },
        text = {
            Column {
                item.help?.let { Text(it, color = c.dim, style = SmallStyle) }
                OutlinedTextField(
                    state = field,
                    lineLimits = if (multiline) TextFieldLineLimits.MultiLine(4, 8) else TextFieldLineLimits.SingleLine,
                    textStyle = if (number || item.kind == SettingKind.DURATION) MonoStyle else BodyStyle,
                    supportingText = hint?.let { { Text(it) } },
                    keyboardOptions = KeyboardOptions(keyboardType = if (number) KeyboardType.Number else KeyboardType.Text),
                    modifier = Modifier.fillMaxWidth().focusRequester(focus).testTag("edit_value"),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val text = field.text.toString()
                val t = text.trim()
                onDone(
                    when {
                        number -> t.toLongOrNull() ?: t
                        t.isEmpty() && (item.kind == SettingKind.TEXT || multiline) -> null
                        multiline -> text.trimEnd()
                        else -> t
                    },
                )
            }, modifier = Modifier.testTag("edit_ok")) { Text(stringResource(R.string.ok)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/** 秒数写成终端那样的 `1h`、`30m`、`90s`（整小时、整分钟时用大的单位）。 */
fun seconds(s: Long): String = when {
    s > 0 && s % 3600 == 0L -> "${s / 3600}h"
    s > 0 && s % 60 == 0L -> "${s / 60}m"
    else -> "${s}s"
}
