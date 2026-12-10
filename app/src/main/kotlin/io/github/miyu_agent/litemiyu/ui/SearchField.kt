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
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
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
 *
 * [pinTop]：框在一页长内容的中间、下半（供应商的模型列表、添加供应商的「更多」、选模型的列表）时给真：拿到焦点、键盘的高变了的时候，
 * 把框滚到能放内容的那一块的最上面，筛出来的接在它下面露在键盘上面（帮手一百四十一：协调人在真机上看到「更多供应商…」的框在屏幕下半，
 * 键盘一弹结果全在键盘底下，打字时一个都看不到）。后面的内容不够一屏的，滚到头为止，那时框和结果也都露着。
 */
@Composable
fun SearchField(
    state: TextFieldState,
    hint: String,
    modifier: Modifier = Modifier,
    tag: String = "search",
    tapToFocus: Boolean = false,
    pinTop: Boolean = false,
    /** [pinTop] 时框上面再多露这么多像素（紧挨在上面的小标题，例如资料页「303 个模型」：筛的时候写对上的个数，要看得见）。 */
    pinAbove: Int = 0,
) {
    val c = LocalLm.current
    var armed by remember { mutableStateOf(!tapToFocus) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(armed) { if (armed && tapToFocus) focus.requestFocus() }
    var focused by remember { mutableStateOf(false) }
    val bring = remember { BringIntoViewRequester() }
    val ime = WindowInsets.ime.getBottom(LocalDensity.current)
    val tall = LocalWindowInfo.current.containerSize.height.toFloat()
    // 要露出来的是从框的上沿起一整个窗口那么高的一块：比能放内容的地方高，滚动的容器就把这一块的上沿（框的上沿）对到它自己的上沿
    LaunchedEffect(focused, ime) { if (pinTop && focused) bring.bringIntoView(Rect(0f, -pinAbove.toFloat(), 1f, tall)) }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        // 要露出来的那一块从外面给的留白的上沿算起（框上面那 8dp 也露着）
        modifier = Modifier
            .bringIntoViewRequester(bring)
            .then(modifier)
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
                    .onFocusChanged {
                        focused = it.isFocused
                        if (tapToFocus && !it.isFocused && armed && state.text.isEmpty()) armed = false
                    }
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
