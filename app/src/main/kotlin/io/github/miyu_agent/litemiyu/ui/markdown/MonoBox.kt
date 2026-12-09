package io.github.miyu_agent.litemiyu.ui.markdown

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.miyu_agent.litemiyu.ui.theme.Mono

/** 等宽字的样式（代码、命令的输出）。 */
val MonoStyle = TextStyle(fontFamily = Mono, fontSize = 13.sp, lineHeight = 18.sp)

/**
 * 一段等宽的字：横向可滚，不折行。行数多于 [LAZY_LINES] 的限高（[maxHeight]）、里面竖着滚，只排看得见的那几行，
 * 不把几千行一次排出来；短的照原样排。[shared] 是外面那一层给的横着滚的状态（整块都能拖的代码块，[CodeView]），没给的自己取。
 * [endGap] 是横着滚的内容末尾多留的空（[CodeView] 浮在右上角的复制键那么宽）：滚到头时最后一个字落在复制键的左边，不被它盖住。
 */
@Composable
fun MonoBox(text: String, color: Color, modifier: Modifier = Modifier, maxHeight: Int = 280, style: TextStyle = MonoStyle, shared: ScrollState? = null, endGap: Dp = 0.dp) {
    val lines = remember(text) { text.removeSuffix("\n").split('\n') }
    // 滚到哪儿记在回答那一项上（[ScrollKeep]）：正文出完时这一块被重新建，位置不回到开头
    val key = keepKey(MONO_KEY, text)
    val across = shared ?: rememberKeptScroll(key)
    if (lines.size <= LAZY_LINES) {
        Box(modifier.horizontalScroll(across)) {
            Text(text.removeSuffix("\n"), style = style, color = color, softWrap = false, modifier = Modifier.padding(end = endGap))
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
            items(lines.size) { k -> Text(lines[k], style = style, color = color, softWrap = false, modifier = Modifier.padding(end = endGap)) }
        }
    }
}

const val LAZY_LINES = 30

/** 代码块、等宽的字记滚动位置用的名字的头（[keepKey]）。 */
internal const val MONO_KEY = "mono"
internal const val CODE_KEY = "code"
