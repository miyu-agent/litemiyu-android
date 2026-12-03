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

/** 行内代码里能点的本机文件的地址前缀。 */
const val FILE_LINK = "file://"

/** 行内代码写的像一个绝对路径：斜杠开头、不止一段、不换行（文件名里可以有空格）。 */
internal fun looksLikePath(s: String): Boolean =
    s.length > 2 && s.startsWith("/") && s.indexOf('/', 1) > 0 && '\n' !in s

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
                    // 写的是一个本机文件的绝对路径（回答里提到的文件）：能点，点了由对话页的 UriHandler 出「用别的应用打开」「分享」
                    // （ui/media/FileActions.kt）。样子还是行内代码，不画成链接色；下面那条细虚线由 LinkText 画（[FILE_LINK]）。
                    // 只认真有这个文件的（看一眼文件在不在，同一块只拼一次）。
                    if (looksLikePath(i.text) && java.io.File(i.text).isFile) {
                        withLink(LinkAnnotation.Url(FILE_LINK + i.text, TextLinkStyles(SpanStyle()))) { append(i.text) }
                    } else {
                        append(i.text)
                    }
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
