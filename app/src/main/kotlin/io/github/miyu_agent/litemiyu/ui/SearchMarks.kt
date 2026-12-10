package io.github.miyu_agent.litemiyu.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import io.github.miyu_agent.litemiyu.engine.Search
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm

/**
 * 一段字，搜索 [query] 对上的那几个字换成强调色加粗（终端 `ui/rows.rs` 的 `marked`：2026-10-23 项目主人「搜索匹配到的文字我希望颜色
 * 能不一样」；对上的字是 [Search.marks]，同一套模糊搜索）。没在搜的原样。字的别的样子（颜色、大小）照外面的 `Text`。
 */
@Composable
fun marked(text: String, query: String): AnnotatedString {
    val accent = LocalLm.current.accent
    return remember(text, query, accent) { marked(text, query, accent) }
}

/** 同上，颜色由外面给（不在组合里时用）。 */
fun marked(text: String, query: String, accent: Color): AnnotatedString {
    val marks = Search.marks(query, text)
    if (marks.isEmpty()) return AnnotatedString(text)
    return buildAnnotatedString {
        append(text)
        for (r in marks) addStyle(SpanStyle(color = accent, fontWeight = FontWeight.Bold), r.first, r.last + 1)
    }
}
