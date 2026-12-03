package io.github.miyu_agent.litemiyu.markdown

/**
 * 正文里的网址（docs/02 第八节第 2 条「超链接」）：
 * - 裸露的网址只认 `http://`、`https://` 开头的；前面紧挨着英文字母、数字的不算（`xhttp://`），紧挨着中文的算（「见https://…」）。
 * - 到空白、`<>"` 和反引号、中文的标点（句号、逗号、括号、引号……）、全角符号为止；网址里的中文字照收（`/wiki/北京`）。
 * - 末尾的英文标点不算进去（`.,;:!?'"*_~`）；右括号、右方括号只在网址里没有配对的左括号时去掉（`(见 https://a.com/x_(y))`）。
 * - Markdown 的链接：`http`、`https`、`mailto`、`tel` 的能点（后两种交给系统）；别的协议的照普通文字画。
 */
object Urls {
    /** [s] 在 [i] 处是不是一个裸网址的开头。 */
    fun startsAt(s: CharSequence, i: Int, until: Int = s.length): Boolean {
        if (i > 0 && isAsciiAlnum(s[i - 1])) return false
        val n = when {
            s.regionMatches(i, "https://", 0, 8, ignoreCase = true) -> 8
            s.regionMatches(i, "http://", 0, 7, ignoreCase = true) -> 7
            else -> return false
        }
        return i + n < until && !stops(s[i + n])
    }

    /** 从 [i]（一个裸网址的开头）起，网址到哪里为止（不含）。 */
    fun endAt(s: CharSequence, i: Int, until: Int = s.length): Int {
        var j = i
        while (j < until && !stops(s[j])) j++
        while (j > i) {
            val c = s[j - 1]
            val drop = c in TRAILING || (c == ')' && unbalanced(s, i, j, '(', ')')) || (c == ']' && unbalanced(s, i, j, '[', ']'))
            if (!drop) break
            j--
        }
        return j
    }

    /** 一段字里所有裸网址的位置（测试、别处要用时）。 */
    fun find(s: CharSequence): List<IntRange> {
        val out = ArrayList<IntRange>()
        var i = 0
        while (i < s.length) {
            if ((s[i] == 'h' || s[i] == 'H') && startsAt(s, i)) {
                val end = endAt(s, i)
                out += i until end
                i = end
            } else {
                i++
            }
        }
        return out
    }

    /** Markdown 链接的地址能不能点：`http`、`https`、`mailto`、`tel`。 */
    fun clickable(target: String): Boolean {
        val colon = target.indexOf(':')
        if (colon <= 0) return false
        return target.substring(0, colon).lowercase() in SCHEMES
    }

    private val SCHEMES = setOf("http", "https", "mailto", "tel")
    private const val TRAILING = ".,;:!?'\"*_~"

    private fun isAsciiAlnum(c: Char) = c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9'

    /** 到这个字为止：空白、`<>"`、反引号、中文标点、全角符号。 */
    private fun stops(c: Char): Boolean =
        c.isWhitespace() || c == '<' || c == '>' || c == '"' || c == '`' ||
            c in '　'..'〿' || c in '＀'..'￯' || c in '‘'..'‟' || c == '…' || c == '—'

    private fun unbalanced(s: CharSequence, from: Int, to: Int, open: Char, close: Char): Boolean {
        var n = 0
        for (k in from until to) {
            if (s[k] == open) n++ else if (s[k] == close) n--
        }
        return n < 0
    }
}
