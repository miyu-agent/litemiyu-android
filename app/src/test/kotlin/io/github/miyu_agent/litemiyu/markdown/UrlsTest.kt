package io.github.miyu_agent.litemiyu.markdown

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 正文里的网址：从哪儿到哪儿、结尾的标点、中文标点、括号；Markdown 链接的协议。 */
class UrlsTest {
    private fun urls(s: String) = Urls.find(s).map { s.substring(it) }

    @Test
    fun bareUrlsStopAtSpacesAndTrailingPunctuation() {
        assertEquals(listOf("https://example.com/docs/timeline?tab=1"), urls("或者直接看 https://example.com/docs/timeline?tab=1."))
        assertEquals(listOf("http://a.b/c"), urls("Go to http://a.b/c, then."))
        assertEquals(listOf("HTTPS://A.COM"), urls("大写 HTTPS://A.COM!"))
        assertEquals(emptyList<String>(), urls("xhttps://a.com 不算，https:// 也不算"))
    }

    @Test
    fun chinesePunctuationEndsTheUrlButChineseLettersStay() {
        assertEquals(listOf("https://example.com/中文路径"), urls("见https://example.com/中文路径。别的"))
        assertEquals(listOf("https://zh.wikipedia.org/wiki/北京"), urls("（https://zh.wikipedia.org/wiki/北京）"))
        assertEquals(listOf("https://a.com/x"), urls("「https://a.com/x」，还有🙂"))
        assertEquals(listOf("https://a.com"), urls("https://a.com，https"))
    }

    @Test
    fun closingBracketsOnlyWhenUnbalanced() {
        assertEquals(listOf("https://en.wikipedia.org/wiki/Rust_(language)"), urls("see https://en.wikipedia.org/wiki/Rust_(language)."))
        assertEquals(listOf("https://a.com/x"), urls("(see https://a.com/x)"))
        assertEquals(listOf("https://a.com/x"), urls("[https://a.com/x]"))
    }

    @Test
    fun onlySomeSchemesAreClickable() {
        assertTrue(Urls.clickable("https://a.com"))
        assertTrue(Urls.clickable("mailto:someone@example.com"))
        assertTrue(Urls.clickable("TEL:+81-3-0000-0000"))
        assertFalse(Urls.clickable("ftp://example.com/file"))
        assertFalse(Urls.clickable("javascript:alert(1)"))
        assertFalse(Urls.clickable("notes.md"))
    }

    @Test
    fun theParserLinksBareUrlsButNotCodeOrOtherSchemes() {
        fun links(md: String) = InlineParser.parse(md).filterIsInstance<Inline.Link>().map { it.url }
        assertEquals(listOf("https://example.com/中文路径"), links("见https://example.com/中文路径。"))
        assertEquals(emptyList<String>(), links("`https://example.com/in-code`"))
        assertEquals(emptyList<String>(), links("[文件](ftp://example.com/file) 和 [脚本](javascript:x)"))
        assertEquals(listOf("mailto:a@b.c", "tel:+1"), links("[写信](mailto:a@b.c)、[打电话](tel:+1)"))
        // 别的协议的链接只留字
        assertEquals("文件", InlineParser.parse("[文件](ftp://x)").plainText())
    }
}
