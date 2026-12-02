package io.github.miyu_agent.litemiyu.ui.settings

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.foundation.text.input.clearText
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.acp.Secret
import io.github.miyu_agent.litemiyu.ui.LmIcons
import io.github.miyu_agent.litemiyu.ui.markdown.MonoStyle

/**
 * 密钥的输入框里的字：只活在这一页的组合里（不进 [io.github.miyu_agent.litemiyu.engine.SettingsState]、不进保存的界面状态，
 * 所以转屏、进程被结束以后不会留下），离开这一页时清掉。
 */
@Composable
fun rememberKeyState(): TextFieldState {
    val state = remember { TextFieldState() }
    DisposableEffect(state) { onDispose { state.clearText() } }
    return state
}

/** 输入框里的密钥交给核心用的形式；空的是 null。 */
fun TextFieldState.secretOrNull(): Secret? = text.toString().trim().takeIf { it.isNotEmpty() }?.let(::Secret)

/** 密钥的输入框：密码样式，右边一只眼睛点一下显示、再点藏起。[saved] 为真时下面写「已保存，留空保持不变」。 */
@Composable
fun KeyField(state: TextFieldState, enabled: Boolean, saved: Boolean, modifier: Modifier = Modifier) {
    var shown by remember { mutableStateOf(false) }
    OutlinedSecureTextField(
        state = state,
        enabled = enabled,
        label = { Text(stringResource(R.string.key)) },
        supportingText = if (saved) ({ Text(stringResource(R.string.key_saved_keep)) }) else null,
        textObfuscationMode = if (shown) TextObfuscationMode.Visible else TextObfuscationMode.Hidden,
        textStyle = MonoStyle,
        trailingIcon = {
            IconButton(onClick = { shown = !shown }, modifier = Modifier.testTag("key_eye")) {
                Icon(
                    if (shown) LmIcons.EyeOff else LmIcons.Eye,
                    stringResource(if (shown) R.string.key_hide else R.string.key_show),
                )
            }
        },
        modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).testTag("key_input"),
    )
}
