package io.github.miyu_agent.litemiyu.markdown.code

/**
 * 时间线里不是流式的几处代码一次着完色：点开一步看到的命令、读文件的结果（[numbered]）、差异卡片（[diffLines]）。
 * 流式的代码块走 [CodeColoring]。
 */
object ColorText {
    /** 整段 [text] 一行一行着色（命令）。 */
    fun whole(lang: Language, text: String): Spans {
        val h = Highlighter(lang)
        val out = Spans()
        var at = 0
        while (at <= text.length) {
            val nl = text.indexOf('\n', at).let { if (it < 0) text.length else it }
            h.line(text, at, nl, out)
            at = nl + 1
        }
        return out
    }

    /**
     * 读文件的工具交回的字（核心 `tools/read/lines.rs`：每行是「行号、一个制表符、原文」，最后可能跟一句「还有多少行」）：只给
     * 行号后面的原文着色，一行接一行（块注释、三引号跨行照样接上）；不是这个样子的行（那一句说明）不着色、不打断前后的状态。
     */
    fun numbered(lang: Language, text: String): Spans {
        val h = Highlighter(lang)
        val out = Spans()
        var at = 0
        while (at <= text.length) {
            val nl = text.indexOf('\n', at).let { if (it < 0) text.length else it }
            var j = at
            while (j < nl && text[j] in '0'..'9') j++
            if (j > at && j < nl && text[j] == '\t') h.line(text, j + 1, nl, out)
            at = nl + 1
        }
        return out
    }

    /** 差异里的一行是哪一边的：两边都有（不变的）、只在旧文件里（删的）、只在新文件里（加的）。 */
    const val BOTH = 0
    const val OLD = 1
    const val NEW = 2

    /**
     * 差异卡片的一行一行（每行是一个单独的字符串）：旧文件、新文件各走一个着色的，删的行只走旧的、加的行只走新的、不变的两边都走
     * （画新的那一边的），块注释、三引号在各自那一边接得上。交回每一行的段（下标照那一行自己的字）。
     */
    fun diffLines(lang: Language, lines: List<String>, sides: IntArray): Array<Spans> {
        val old = Highlighter(lang)
        val new = Highlighter(lang)
        val scratch = Spans()
        return Array(lines.size) { k ->
            val t = lines[k]
            val out = Spans(4)
            when (sides[k]) {
                OLD -> old.line(t, 0, t.length, out)
                NEW -> new.line(t, 0, t.length, out)
                else -> {
                    new.line(t, 0, t.length, out)
                    scratch.clear()
                    old.line(t, 0, t.length, scratch)
                }
            }
            out
        }
    }
}
