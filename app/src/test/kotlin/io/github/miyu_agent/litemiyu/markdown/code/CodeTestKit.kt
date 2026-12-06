package io.github.miyu_agent.litemiyu.markdown.code

import org.junit.Assert.assertTrue

/** 测试用：一段代码着色以后的每一段（字、种类），没上色的字种类是 [Tok.PLAIN]；顺手查段不重叠、不出界、拼起来就是原文。 */
fun pieces(code: String, lang: String): List<Pair<String, Int>> {
    val c = CodeColoring(CodeLanguages.find(lang) ?: return listOf(code to Tok.PLAIN)).update(code)
    return piecesOf(c)
}

fun piecesOf(c: Colored): List<Pair<String, Int>> {
    val out = ArrayList<Pair<String, Int>>()
    val text = c.text
    for (k in 0 until c.lineCount) {
        var at = c.lineStart(k)
        val end = c.lineEnd(k)
        c.forEachSpan(k) { s, e, kind ->
            assertTrue("段从 $s 到 $e 在第 $k 行 [$at, $end) 里、不和前一段重叠", s >= at && e <= end && s < e)
            if (s > at) out += text.substring(at, s) to Tok.PLAIN
            out += text.substring(s, e) to kind
            at = e
        }
        if (end > at) out += text.substring(at, end) to Tok.PLAIN
        if (k < c.lineCount - 1) out += "\n" to Tok.PLAIN
    }
    val joined = out.joinToString("") { it.first }
    assertTrue("拼起来就是原文", joined == text)
    return out
}

/** [text] 那一段是哪一种（找第一个一字不差的段）；没有这一段的是 null。 */
fun List<Pair<String, Int>>.kindOf(text: String): Int? = firstOrNull { it.first == text }?.second
