package io.github.miyu_agent.litemiyu.ui.chat

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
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
 * 输入框：多行，最多长到 6 行；右边是发送键，一轮在跑的时候变成停止键（发 session/cancel）。跑着的时候还能打字，
 * 核心同一时刻只答一句（正忙时回 -32600），所以发不出去，提示要等这一轮结束。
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
    Row(
        verticalAlignment = Alignment.Bottom,
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 12.dp, end = 4.dp, top = 6.dp),
    ) {
        Box(
            Modifier
                .weight(1f)
                .heightIn(min = 48.dp)
                .border(1.dp, c.faint, RoundedCornerShape(8.dp))
                .padding(horizontal = 12.dp, vertical = 12.dp),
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
        if (running) {
            IconButton(onClick = onStop, modifier = Modifier.testTag("stop")) {
                Icon(LmIcons.Stop, stringResource(R.string.stop), tint = c.error)
            }
        } else {
            IconButton(
                onClick = onSend,
                enabled = canSend && input.text.isNotBlank(),
                colors = IconButtonDefaults.iconButtonColors(contentColor = c.accent, disabledContentColor = c.faint),
                modifier = Modifier.testTag("send"),
            ) {
                Icon(LmIcons.Send, stringResource(R.string.send))
            }
        }
    }
    if (running && input.text.isNotBlank()) {
        Text(
            stringResource(R.string.input_wait),
            color = c.dim,
            style = SmallStyle,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
        )
    }
}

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
