package io.github.miyu_agent.litemiyu.ui.markdown

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.em
import io.github.miyu_agent.litemiyu.markdown.Inline
import io.github.miyu_agent.litemiyu.ui.theme.LmColors
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm
import io.github.miyu_agent.litemiyu.ui.theme.Mono

/** 行内元素拼成带样式的字；链接点了由系统浏览器打开（LinkAnnotation.Url 走 LocalUriHandler）。同一份只拼一次。 */
@Composable
fun rememberInlines(inlines: List<Inline>): AnnotatedString {
    val c = LocalLm.current
    return remember(inlines, c) { buildInlines(inlines, c) }
}

fun buildInlines(inlines: List<Inline>, c: LmColors): AnnotatedString = buildAnnotatedString {
    fun add(list: List<Inline>) {
        for (i in list) {
            when (i) {
                is Inline.Text -> append(i.text)
                is Inline.Bold -> withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { add(i.children) }
                is Inline.Italic -> withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { add(i.children) }
                is Inline.Strike -> withStyle(SpanStyle(textDecoration = TextDecoration.LineThrough)) { add(i.children) }
                // 行内代码：和正文同色、底色很淡、字小一点（一段里好几处时不花）；span 里的 em 乘的是这一段的字号，不受最外层
                // em 的那个缺陷影响（见 MdStyles.headingStyle）。
                is Inline.Code -> withStyle(SpanStyle(fontFamily = Mono, fontSize = 0.9.em, background = c.panel)) {
                    append(i.text)
                }
                is Inline.Link -> {
                    val style = TextLinkStyles(SpanStyle(color = c.link, textDecoration = TextDecoration.Underline))
                    withLink(LinkAnnotation.Url(i.url, style)) {
                        if (i.image) append("🖼 ")
                        add(i.children)
                    }
                }
                Inline.Break -> append('\n')
            }
        }
    }
    add(inlines)
}
