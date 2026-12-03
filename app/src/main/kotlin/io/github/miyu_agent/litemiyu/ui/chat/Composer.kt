package io.github.miyu_agent.litemiyu.ui.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.ui.LmIcons
import io.github.miyu_agent.litemiyu.ui.markdown.BodyStyle
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm

/**
 * 输入区（docs/02 第七节第 1 条）：圆角的输入框，左边「＋」（附件，[leading]），右边圆形的发送或停止键（停止发 session/cancel）。
 * 点了发送以后收起键盘、输入框失去焦点，这一轮的输出整屏都看得见（docs/02 第八节第 2 条：项目主人试过不收以后改回收起）。
 * 空着时框里写 [hint]（一条小提示，[io.github.miyu_agent.litemiyu.engine.Tips]）。[focus] 给外面在撤回、填命令时把焦点放回来。
 * 在跑的时候输入框里有字（或者带着附件，[attached]），右边是发送（排进队里，第七节第 4 条）；都没有是停止。
 */
@Composable
fun Composer(
    input: TextFieldState,
    running: Boolean,
    canSend: Boolean,
    onSend: () -> Unit,
    onStop: () -> Unit,
    modifier: Modifier = Modifier,
    attached: Boolean = false,
    hint: String = "",
    focus: FocusRequester? = null,
    leading: @Composable () -> Unit = {},
) {
    val c = LocalLm.current
    val scheme = MaterialTheme.colorScheme
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    Row(
        verticalAlignment = Alignment.Bottom,
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 4.dp, end = 8.dp, top = 8.dp),
    ) {
        leading()
        Box(
            Modifier
                .weight(1f)
                .heightIn(min = 48.dp)
                .background(scheme.surfaceContainerHigh, FieldShape)
                .padding(horizontal = 18.dp, vertical = 12.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            BasicTextField(
                state = input,
                textStyle = BodyStyle.copy(color = c.text),
                cursorBrush = SolidColor(c.accent),
                lineLimits = TextFieldLineLimits.MultiLine(maxHeightInLines = 6),
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (focus != null) Modifier.focusRequester(focus) else Modifier)
                    .testTag("input"),
            )
            if (input.text.isEmpty()) {
                Text(hint.ifEmpty { stringResource(R.string.input_hint) }, color = c.faint, style = BodyStyle, maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.testTag("input_hint"))
            }
        }
        Spacer(Modifier.width(4.dp))
        val typed = input.text.isNotBlank() || attached
        if (running && !typed) {
            RoundButton(
                onClick = onStop,
                enabled = true,
                container = c.text,
                tag = "stop",
                description = stringResource(R.string.stop),
            ) { Icon(LmIcons.Stop, null, tint = scheme.surface, modifier = Modifier.size(16.dp)) }
        } else {
            val enabled = canSend && typed
            RoundButton(
                onClick = {
                    // 先收键盘、放掉焦点，再发（发的时候清空输入框）：反过来的话清空让输入法重新接上输入框，键盘收到一半又弹出来再收
                    // （h37 在模拟器上量到：收 → 300 毫秒后又弹出 → 再收）
                    focusManager.clearFocus()
                    keyboard?.hide()
                    onSend()
                },
                enabled = enabled,
                container = if (enabled) c.accent else scheme.surfaceContainerHigh,
                tag = "send",
                description = stringResource(R.string.send),
            ) { Icon(LmIcons.Send, null, tint = if (enabled) scheme.onPrimary else c.faint, modifier = Modifier.size(20.dp)) }
        }
    }
}

/** 圆形的按钮：圆 40dp，触摸目标 48dp。 */
@Composable
private fun RoundButton(
    onClick: () -> Unit,
    enabled: Boolean,
    container: Color,
    tag: String,
    description: String,
    content: @Composable () -> Unit,
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(48.dp)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description }
            .testTag(tag),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(40.dp)
                .background(container, CircleShape),
        ) { content() }
    }
}

private val FieldShape = RoundedCornerShape(24.dp)
