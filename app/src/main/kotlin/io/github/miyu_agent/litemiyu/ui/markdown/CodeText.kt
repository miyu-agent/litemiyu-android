package io.github.miyu_agent.litemiyu.ui.markdown

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import io.github.miyu_agent.litemiyu.markdown.code.Colored
import io.github.miyu_agent.litemiyu.markdown.code.Spans
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm
import io.github.miyu_agent.litemiyu.ui.theme.SyntaxColors

/**
 * 着了色的代码（[Colored]）：同 [MonoBox]（横向可滚、不折行；多于 [LAZY_LINES] 行的限高、只排看得见的几行；[shared] 同它），字是原文，
 * 颜色是叠在上面的样子（选中复制、读屏拿到的都是原文）。没认出来的字用 [color]。
 */
@Composable
fun CodeBox(code: Colored, color: Color, modifier: Modifier = Modifier, maxHeight: Int = 280, style: TextStyle = MonoStyle, shared: ScrollState? = null) {
    val ink = LocalLm.current.syntax
    // 滚到哪儿记在回答那一项上（[ScrollKeep]）：正文出完时这一块被重新建，位置不回到开头；[shared] 同 [MonoBox]
    val key = keepKey(CODE_KEY, code.text)
    val across = shared ?: rememberKeptScroll(key)
    if (code.lineCount <= LAZY_LINES) {
        Box(modifier.horizontalScroll(across)) {
            Text(code.annotated(0, code.lineCount, ink), style = style, color = color, softWrap = false)
        }
    } else {
        // 竖着滚的这一块占满代码块的宽（fillMaxWidth）：不然它只有最长那一行那么宽，行都短时手指落在右边空白里碰不到它（帮手一百二十二）
        LazyColumn(
            modifier
                .fillMaxWidth()
                .heightIn(max = maxHeight.dp)
                .horizontalScroll(across),
            state = rememberKeptList(key),
        ) {
            items(code.lineCount) { k -> Text(code.annotated(k, k + 1, ink), style = style, color = color, softWrap = false) }
        }
    }
}

/** 第 [from] 到 [to]（不含）行着好色的字（行和行之间是原文的换行，末尾不带换行）。只建这几行的，不碰别的行。 */
fun Colored.annotated(from: Int, to: Int, ink: SyntaxColors): AnnotatedString {
    val a = lineStart(from)
    val b = lineEnd(to - 1)
    val out = AnnotatedString.Builder(b - a)
    out.append(text, a, b)
    for (k in from until to) {
        forEachSpan(k) { s, e, kind -> out.addStyle(ink.styles[kind], s - a, e - a) }
    }
    return out.toAnnotatedString()
}

/** [text] 叠上 [spans] 的颜色（下标照 [text] 自己的）。 */
fun Spans.annotate(text: String, ink: SyntaxColors): AnnotatedString {
    if (count == 0) return AnnotatedString(text)
    val out = AnnotatedString.Builder(text)
    for (k in 0 until count) out.addStyle(ink.styles[kind(k)], start(k), end(k))
    return out.toAnnotatedString()
}
