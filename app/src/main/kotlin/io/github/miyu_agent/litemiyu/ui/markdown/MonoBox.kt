package io.github.miyu_agent.litemiyu.ui.markdown

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.miyu_agent.litemiyu.ui.theme.Mono

/** 等宽字的样式（代码、命令的输出）。 */
val MonoStyle = TextStyle(fontFamily = Mono, fontSize = 13.sp, lineHeight = 18.sp)

/**
 * 一段等宽的字：横向可滚，不折行。行数多于 [LAZY_LINES] 的限高（[maxHeight]）、里面竖着滚，只排看得见的那几行，
 * 不把几千行一次排出来；短的照原样排。
 */
@Composable
fun MonoBox(text: String, color: Color, modifier: Modifier = Modifier, maxHeight: Int = 280, style: TextStyle = MonoStyle) {
    val lines = remember(text) { text.removeSuffix("\n").split('\n') }
    if (lines.size <= LAZY_LINES) {
        Box(modifier.horizontalScroll(rememberScrollState())) {
            Text(text.removeSuffix("\n"), style = style, color = color, softWrap = false)
        }
    } else {
        // 竖着滚的这一块占满代码块的宽（fillMaxWidth）：不然它只有最长那一行那么宽，行都短时手指落在右边空白里碰不到它（帮手一百二十二）
        LazyColumn(
            modifier
                .fillMaxWidth()
                .heightIn(max = maxHeight.dp)
                .horizontalScroll(rememberScrollState()),
        ) {
            items(lines.size) { k -> Text(lines[k], style = style, color = color, softWrap = false) }
        }
    }
}

const val LAZY_LINES = 30
