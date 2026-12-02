package io.github.miyu_agent.litemiyu.markdown

/**
 * 行内的解析：粗体、斜体、删除线、行内代码、链接、图片（当链接）、自动链接、裸的网址、反斜杠转义、换行。
 *
 * 够用就行，不追求和 CommonMark 逐字一致：找不到结尾的记号照原样当文字。为了奇怪的输入（几万个不成对的 `*`、`[`）不变成
 * 平方的时间：每种「往后找结尾」记下找不到的起点（之后从更后面找也一定找不到），链接的方括号、圆括号只往后找有限的长度。
 */
object InlineParser {
    private const val MAX_DEPTH = 8
    private const val LINK_TEXT_WINDOW = 1_000
    private const val LINK_URL_WINDOW = 2_000

    fun parse(text: String): List<Inline> = Scanner(text).run(0, text.length, 0)

    private class Scanner(val s: String) {
        /** 键是要找的结尾记号，值是从这里往后已经知道找不到的起点。 */
        private val missing = HashMap<String, Int>()

        fun run(from: Int, until: Int, depth: Int): List<Inline> {
            val out = ArrayList<Inline>()
            val text = StringBuilder()
            fun flush() {
                if (text.isNotEmpty()) {
                    out.add(Inline.Text(text.toString()))
                    text.setLength(0)
                }
            }
            if (depth > MAX_DEPTH) {
                return listOf(Inline.Text(s.substring(from, until)))
            }
            var i = from
            while (i < until) {
                val c = s[i]
                when {
                    c == '\\' && i + 1 < until && s[i + 1] == '\n' -> {
                        flush(); out.add(Inline.Break); i += 2
                    }
                    c == '\\' && i + 1 < until && s[i + 1].isAsciiPunct() -> {
                        text.append(s[i + 1]); i += 2
                    }
                    c == '\n' -> {
                        while (text.isNotEmpty() && text.last() == ' ') text.setLength(text.length - 1)
                        flush(); out.add(Inline.Break); i++
                    }
                    c == '`' -> {
                        val run = runLength(i, until, '`')
                        val close = findBackticks(i + run, until, run)
                        if (close < 0) {
                            text.append(s, i, i + run); i += run
                        } else {
                            flush()
                            out.add(Inline.Code(trimCode(s.substring(i + run, close))))
                            i = close + run
                        }
                    }
                    c == '*' || c == '_' -> {
                        val consumed = emphasis(i, until, depth, out, text, ::flush)
                        i += consumed
                    }
                    c == '~' && i + 1 < until && s[i + 1] == '~' -> {
                        val close = findCloser(i + 2, until, "~~")
                        if (close < 0 || close == i + 2 || s[i + 2].isWhitespace()) {
                            text.append("~~"); i += 2
                        } else {
                            flush(); out.add(Inline.Strike(run(i + 2, close, depth + 1))); i = close + 2
                        }
                    }
                    c == '!' && i + 1 < until && s[i + 1] == '[' -> {
                        val end = link(i + 1, until, depth, out, image = true, flush = ::flush)
                        if (end < 0) {
                            text.append('!'); i++
                        } else {
                            i = end
                        }
                    }
                    c == '[' -> {
                        val end = link(i, until, depth, out, image = false, flush = ::flush)
                        if (end < 0) {
                            text.append('['); i++
                        } else {
                            i = end
                        }
                    }
                    c == '<' -> {
                        val end = autolink(i, until)
                        if (end < 0) {
                            text.append('<'); i++
                        } else {
                            val url = s.substring(i + 1, end)
                            flush(); out.add(Inline.Link(listOf(Inline.Text(url)), url)); i = end + 1
                        }
                    }
                    c == 'h' && (i == from || !s[i - 1].isLetterOrDigit()) && startsUrl(i, until) -> {
                        val end = bareUrlEnd(i, until)
                        val url = s.substring(i, end)
                        flush(); out.add(Inline.Link(listOf(Inline.Text(url)), url)); i = end
                    }
                    else -> {
                        text.append(c); i++
                    }
                }
            }
            flush()
            return out
        }

        /** `*`、`_` 开头：成对的读成粗体、斜体，交回吃掉的字数；不成对的照原样当文字。 */
        private fun emphasis(
            i: Int,
            until: Int,
            depth: Int,
            out: MutableList<Inline>,
            text: StringBuilder,
            flush: () -> Unit,
        ): Int {
            val c = s[i]
            val run = runLength(i, until, c)
            val after = i + run
            // 开头的记号后面不能是空白；下划线还要在词的边界上（snake_case 里的不算）。
            val opens = after < until && !s[after].isWhitespace() &&
                (c == '*' || i == 0 || !s[i - 1].isLetterOrDigit())
            if (!opens || run > 3) {
                text.append(s, i, after)
                return run
            }
            val marker = c.toString().repeat(run)
            val close = findCloser(after, until, marker, underscore = c == '_')
            if (close < 0 || close == after) {
                // 三个找不到三个的，试试只当一个（斜体）。
                if (run > 1) {
                    text.append(s, i, i + run - 1)
                    return run - 1
                }
                text.append(c)
                return 1
            }
            flush()
            val inner = run(after, close, depth + 1)
            out.add(
                when (run) {
                    1 -> Inline.Italic(inner)
                    2 -> Inline.Bold(inner)
                    else -> Inline.Bold(listOf(Inline.Italic(inner)))
                },
            )
            return close + run - i
        }

        /** 从 [from] 往后找 [marker]：前一个字不是空白、不是同一种记号的一部分；跳过行内代码。找不到交回 -1。 */
        private fun findCloser(from: Int, until: Int, marker: String, underscore: Boolean = false): Int {
            val key = marker
            missing[key]?.let { if (from >= it) return -1 }
            val ch = marker[0]
            var j = from
            while (j < until) {
                val c = s[j]
                if (c == '\\') {
                    j += 2; continue
                }
                if (c == '`') {
                    val run = runLength(j, until, '`')
                    val close = findBackticks(j + run, until, run)
                    j = if (close < 0) j + run else close + run
                    continue
                }
                if (c == ch) {
                    val run = runLength(j, until, ch)
                    if (run == marker.length && !s[j - 1].isWhitespace() &&
                        (!underscore || j + run >= until || !s[j + run].isLetterOrDigit())
                    ) {
                        return j
                    }
                    j += run
                    continue
                }
                j++
            }
            if (until == s.length) missing[key] = minOf(missing[key] ?: Int.MAX_VALUE, from)
            return -1
        }

        /** 从 [from] 起找恰好 [run] 个反引号连在一起的地方。 */
        private fun findBackticks(from: Int, until: Int, run: Int): Int {
            val key = "`$run"
            missing[key]?.let { if (from >= it) return -1 }
            var j = from
            while (j < until) {
                if (s[j] == '`') {
                    val r = runLength(j, until, '`')
                    if (r == run) return j
                    j += r
                } else {
                    j++
                }
            }
            if (until == s.length) missing[key] = minOf(missing[key] ?: Int.MAX_VALUE, from)
            return -1
        }

        /** `[文字](地址)`；[open] 指着 `[`。成了交回这个链接后面的位置，不成交回 -1。 */
        private fun link(
            open: Int,
            until: Int,
            depth: Int,
            out: MutableList<Inline>,
            image: Boolean,
            flush: () -> Unit,
        ): Int {
            var level = 0
            var j = open
            val limit = minOf(until, open + LINK_TEXT_WINDOW)
            var close = -1
            while (j < limit) {
                when (s[j]) {
                    '\\' -> j++
                    '[' -> level++
                    ']' -> {
                        level--
                        if (level == 0) {
                            close = j
                            break
                        }
                    }
                    '\n' -> if (j + 1 < limit && s[j + 1] == '\n') break
                }
                j++
            }
            if (close < 0 || close + 1 >= until || s[close + 1] != '(') return -1
            var parens = 0
            var k = close + 1
            val urlLimit = minOf(until, close + 1 + LINK_URL_WINDOW)
            var end = -1
            while (k < urlLimit) {
                when (s[k]) {
                    '\\' -> k++
                    '(' -> parens++
                    ')' -> {
                        parens--
                        if (parens == 0) {
                            end = k
                            break
                        }
                    }
                    '\n' -> return -1
                }
                k++
            }
            if (end < 0) return -1
            var target = s.substring(close + 2, end).trim()
            // 去掉可选的标题：(url "标题")
            val space = target.indexOfFirst { it == ' ' || it == '\t' }
            if (space > 0) target = target.substring(0, space)
            target = target.removePrefix("<").removeSuffix(">")
            flush()
            val label = run(open + 1, close, depth + 1)
            out.add(Inline.Link(label.ifEmpty { listOf(Inline.Text(target)) }, target, image))
            return end + 1
        }

        /** `<https://…>`；交回 `>` 的位置，不是自动链接交回 -1。 */
        private fun autolink(open: Int, until: Int): Int {
            if (!startsUrl(open + 1, until)) return -1
            var j = open + 1
            while (j < until && j < open + LINK_URL_WINDOW) {
                val c = s[j]
                if (c == '>') return j
                if (c.isWhitespace() || c == '<') return -1
                j++
            }
            return -1
        }

        private fun startsUrl(i: Int, until: Int): Boolean =
            s.startsWith("https://", i) && i + 8 < until || s.startsWith("http://", i) && i + 7 < until

        /** 裸的网址到空白为止，末尾的标点不算（句号、逗号、右括号、中文标点）。 */
        private fun bareUrlEnd(i: Int, until: Int): Int {
            var j = i
            while (j < until) {
                val c = s[j]
                if (c.isWhitespace() || c == '<' || c == '>' || c == '"' || c.code > 0x2e7f) break
                j++
            }
            while (j > i && s[j - 1] in TRAILING_PUNCT) j--
            return j
        }

        private fun runLength(i: Int, until: Int, c: Char): Int {
            var j = i
            while (j < until && s[j] == c) j++
            return j - i
        }
    }

    private val TRAILING_PUNCT = setOf('.', ',', ';', ':', '!', '?', ')', ']', '\'', '*', '_')

    private fun trimCode(code: String): String {
        val oneLine = code.replace('\n', ' ')
        return if (oneLine.length >= 2 && oneLine.first() == ' ' && oneLine.last() == ' ' && oneLine.isNotBlank()) {
            oneLine.substring(1, oneLine.length - 1)
        } else {
            oneLine
        }
    }

    private fun Char.isAsciiPunct(): Boolean = code in 0x21..0x2f || code in 0x3a..0x40 || code in 0x5b..0x60 ||
        code in 0x7b..0x7e
}
