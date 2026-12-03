package io.github.miyu_agent.litemiyu.ui

import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.clickable
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.ui.markdown.BodyStyle
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm

/**
 * 长列表上面的搜索框（docs/02 第七节第 9 条）：圆角的浅底，左边放大镜，有字时右边一个清空的叉。边打字边筛（筛法在
 * [io.github.miyu_agent.litemiyu.engine.Search]）。
 *
 * [tapToFocus]：只有人点了才拿焦点（会话抽屉：抽屉打开时会把焦点移进抽屉里第一个能拿焦点的东西，不这样的话一打开抽屉就弹键盘）。
 */
@Composable
fun SearchField(state: TextFieldState, hint: String, modifier: Modifier = Modifier, tag: String = "search", tapToFocus: Boolean = false) {
    val c = LocalLm.current
    var armed by remember { mutableStateOf(!tapToFocus) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(armed) { if (armed && tapToFocus) focus.requestFocus() }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 44.dp)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(22.dp))
            .clickable(enabled = !armed) { armed = true }
            // 点在框中间（字的那一块）时，没拿焦点的 BasicTextField 自己把这一下吃掉了，上面的 clickable 收不到，点了没反应：
            // 在 Initial 这一轮先看到按下、抬起（没被拖走的一下点击）就放开焦点。拖着划过去（关抽屉）的不算。
            .pointerInput(tapToFocus) {
                if (!tapToFocus) return@pointerInput
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    if (waitForUpOrCancellation(PointerEventPass.Initial) != null) armed = true
                }
            }
            .padding(start = 14.dp, end = 4.dp),
    ) {
        Icon(LmIcons.Search, null, tint = c.dim, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(10.dp))
        Box(Modifier.weight(1f).padding(vertical = 10.dp), contentAlignment = Alignment.CenterStart) {
            BasicTextField(
                state = state,
                lineLimits = TextFieldLineLimits.SingleLine,
                textStyle = BodyStyle.copy(color = c.text),
                cursorBrush = SolidColor(c.accent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(focus)
                    .focusProperties { canFocus = armed }
                    .onFocusChanged { if (tapToFocus && !it.isFocused && armed && state.text.isEmpty()) armed = false }
                    .testTag(tag),
            )
            if (state.text.isEmpty()) Text(hint, color = c.faint, style = BodyStyle, maxLines = 1)
        }
        if (state.text.isNotEmpty()) {
            IconButton(onClick = { state.clearText() }, modifier = Modifier.testTag("${tag}_clear")) {
                Icon(LmIcons.Close, stringResource(R.string.clear_search), tint = c.dim, modifier = Modifier.size(18.dp))
            }
        } else {
            Spacer(Modifier.width(10.dp))
        }
    }
}

/** 筛出来是空的：写明「没有符合的」，不是空白。 */
@Composable
fun NoMatch(modifier: Modifier = Modifier) {
    Text(
        stringResource(R.string.search_empty),
        color = LocalLm.current.dim,
        style = BodyStyle,
        modifier = modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 24.dp).testTag("no_match"),
    )
}
