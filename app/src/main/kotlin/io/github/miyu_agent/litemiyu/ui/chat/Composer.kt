package io.github.miyu_agent.litemiyu.ui.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.ui.WindowFit
import io.github.miyu_agent.litemiyu.ui.LmIcons
import io.github.miyu_agent.litemiyu.ui.markdown.BodyStyle
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm

/**
 * 输入框（docs/02 第二十节，项目主人 2026-12-04 定，照 DeepSeek 手机应用）：一个圆角的框，里面两行。
 *
 * - 第一行输入：多行时往上长高，最多 6 行，再多在里面滚；空着时写 [hint]（一条小提示，[io.github.miyu_agent.litemiyu.engine.Tips]）。
 * - 第二行：左边 [leading]（「＋」），中间 [model]（模型和思考程度，[ModelButton]），右边圆形的发送或停止键（停止发 session/cancel）。
 *   在跑的时候输入框里有字（或者带着附件，[attached]）是发送（排进队里）；都没有是停止。三样的触摸范围各 48dp、并排不叠，模型那一格
 *   占中间剩下的宽度，放不下自己截短，不挤发送键。
 *
 * 点了发送以后收起键盘、输入框失去焦点（docs/02 第八节第 2 条）。[focus] 给外面在撤回、填命令时把焦点放回来。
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
    model: @Composable () -> Unit = {},
) {
    val c = LocalLm.current
    val scheme = MaterialTheme.colorScheme
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    Column(
        modifier
            .fillMaxWidth()
            .padding(start = 12.dp, end = 12.dp, top = 8.dp)
            .background(scheme.surfaceContainerHigh, FieldShape)
            .testTag("composer"),
    ) {
        Box(Modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, top = 14.dp, bottom = 2.dp)) {
            BasicTextField(
                state = input,
                textStyle = BodyStyle.copy(color = c.text),
                cursorBrush = SolidColor(c.accent),
                // 矮窗口里最多长到三行（docs/02 第二十八节第 1 条），别的照旧六行
                lineLimits = TextFieldLineLimits.MultiLine(maxHeightInLines = if (WindowFit.short()) WindowFit.COMPOSER_LINES_SHORT else WindowFit.COMPOSER_LINES),
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (focus != null) Modifier.focusRequester(focus) else Modifier)
                    .testTag("input"),
            )
            if (input.text.isEmpty()) {
                Text(hint.ifEmpty { stringResource(R.string.input_hint) }, color = c.faint, style = BodyStyle, maxLines = 1,
                    overflow = TextOverflow.Ellipsis, modifier = Modifier.testTag("input_hint"))
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, bottom = 2.dp)) {
            leading()
            Box(Modifier.weight(1f)) { model() }
            Spacer(Modifier.width(4.dp))
            val typed = input.text.isNotBlank() || attached
            if (running && !typed) {
                RoundButton(
                    onClick = onStop,
                    enabled = true,
                    container = c.text,
                    tag = "stop",
                    description = stringResource(R.string.stop),
                ) { Icon(LmIcons.Stop, null, tint = scheme.surface, modifier = Modifier.size(14.dp)) }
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
                    // 框里的底是 surfaceContainerHigh：点不了时的圆用高一档的底，看得出是一个键
                    container = if (enabled) c.accent else scheme.surfaceContainerHighest,
                    tag = "send",
                    description = stringResource(R.string.send),
                ) { Icon(LmIcons.Send, null, tint = if (enabled) scheme.onPrimary else c.faint, modifier = Modifier.size(18.dp)) }
            }
        }
    }
}

/** 圆形的按钮：圆 36dp，触摸目标 48dp。 */
@Composable
internal fun RoundButton(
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
                .size(36.dp)
                .background(container, CircleShape),
        ) { content() }
    }
}

/** 框的圆角（原来一行的输入框是 24dp 的胶囊；两行的框用同一个半径，看着是一家的）。 */
internal val FieldShape = RoundedCornerShape(24.dp)
