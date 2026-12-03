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
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.engine.OpenSession
import io.github.miyu_agent.litemiyu.ui.LmIcons
import io.github.miyu_agent.litemiyu.ui.markdown.BodyStyle
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm
import io.github.miyu_agent.litemiyu.ui.theme.Mono

/**
 * 输入区（docs/02 第七节第 1 条）：圆角的输入框，右边圆形的发送或停止键（停止发 session/cancel）。输入框左边留着「＋」（附件）
 * 的位置，附件做好以前不显示。发出去以后收起键盘，这一轮的输出整屏都看得见。
 */
@Composable
fun Composer(
    input: TextFieldState,
    running: Boolean,
    canSend: Boolean,
    onSend: () -> Unit,
    onStop: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = LocalLm.current
    val scheme = MaterialTheme.colorScheme
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    Row(
        verticalAlignment = Alignment.Bottom,
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 12.dp, end = 8.dp, top = 8.dp),
    ) {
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
                    .testTag("input"),
            )
            if (input.text.isEmpty()) {
                Text(stringResource(R.string.input_hint), color = c.faint, style = BodyStyle)
            }
        }
        Spacer(Modifier.width(4.dp))
        if (running) {
            RoundButton(
                onClick = onStop,
                enabled = true,
                container = c.text,
                tag = "stop",
                description = stringResource(R.string.stop),
            ) { Icon(LmIcons.Stop, null, tint = scheme.surface, modifier = Modifier.size(16.dp)) }
        } else {
            val enabled = canSend && input.text.isNotBlank()
            RoundButton(
                onClick = {
                    onSend()
                    focus.clearFocus()
                    keyboard?.hide()
                },
                enabled = enabled,
                container = if (enabled) c.accent else scheme.surfaceContainerHigh,
                tag = "send",
                description = stringResource(R.string.send),
            ) { Icon(LmIcons.Send, null, tint = if (enabled) scheme.onPrimary else c.faint, modifier = Modifier.size(20.dp)) }
        }
    }
    if (running && input.text.isNotBlank()) {
        Text(
            stringResource(R.string.input_wait),
            color = c.dim,
            style = SmallStyle,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp),
        )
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

/** 状态行：模型名和供应商（点了换模型）、上下文占用。 */
@Composable
fun StatusLine(s: OpenSession, onModel: () -> Unit, modifier: Modifier = Modifier) {
    val c = LocalLm.current
    val option = s.modelOption
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .weight(1f, fill = false)
                .heightIn(min = 48.dp)
                .clickable(enabled = s.model != null, onClickLabel = stringResource(R.string.choose_model), onClick = onModel)
                .testTag("model")
                .padding(horizontal = 12.dp),
        ) {
            Text(
                option?.name.orEmpty(),
                color = c.text,
                fontWeight = FontWeight.Bold,
                style = SmallStyle,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            option?.description?.let {
                Text(" $it", color = c.dim, style = SmallStyle, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            s.effort?.takeIf { it.currentValue != "default" }?.let {
                Text(" · ${it.currentValue}", color = c.dim, style = SmallStyle, maxLines = 1)
            }
        }
        Spacer(Modifier.weight(0.01f))
        val right = when {
            s.compacting -> stringResource(R.string.compacting)
            s.replaying -> stringResource(R.string.replaying)
            s.usage != null -> stringResource(
                R.string.context_usage,
                Format.tokens(s.usage.used),
                Format.tokens(s.usage.size),
                Format.percent(s.usage.used, s.usage.size),
            )
            else -> ""
        }
        Text(right, color = c.dim, fontFamily = Mono, style = SmallStyle, maxLines = 1, modifier = Modifier.padding(end = 12.dp))
    }
}
