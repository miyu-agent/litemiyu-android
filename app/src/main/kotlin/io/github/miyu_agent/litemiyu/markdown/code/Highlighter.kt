package io.github.miyu_agent.litemiyu.markdown.code

/**
 * 一个代码块的着色：一行一行喂，记着上一行走到哪了（块注释、三引号字符串接到下一行）。照终端
 * （LiteMiyu 核心 `crates/lm2-ui/src/markdown/code/{mod,lexer}.rs`，49f8d6d）逐个函数搬过来：词法上的近似，不做语法分析，
 * 只看这一行的字和这一行开头时的 [state]；一个字一个字往前走，不回头，没有正则。
 *
 * 下标都是整段代码里的位置（UTF-16），一行是 `[from, to)`，不拷出子串。
 */
class Highlighter(private val lang: Language?) {
    /** 走到哪了：[CODE] 平常，[COMMENT] 在块注释里，[TRIPLE_DOUBLE]、[TRIPLE_SINGLE] 在三引号字符串里。 */
    var state: Int = CODE

    private var s: String = ""
    private var lineStart = 0
    private var lineEnd = 0
    private var out: Spans = Spans(0)

    /** [token] 交回的这一段是哪一种。 */
    private var kind = Tok.PLAIN

    /** 着色 [text] 的 `[from, to)` 这一行，着好的段加进 [into]。没登记的语言不上色。 */
    fun line(text: String, from: Int, to: Int, into: Spans) {
        val l = lang ?: return
        if (from >= to) return
        s = text
        lineStart = from
        lineEnd = to
        out = into
        if (l.has(Language.DIFF)) diffLine() else scan(l)
    }

    /** diff 的一行：文件头和 `@@` 用宏的颜色，`+` 加的颜色，`-` 删的颜色，别的原色。 */
    private fun diffLine() {
        val kind = when {
            s.startsWith("+++", lineStart) || s.startsWith("---", lineStart) || s.startsWith("@@", lineStart) -> Tok.MACRO
            s[lineStart] == '+' -> Tok.ADDED
            s[lineStart] == '-' -> Tok.REMOVED
            else -> Tok.PLAIN
        }
        out.add(lineStart, lineEnd, kind)
    }

    private fun scan(l: Language) {
        var i = resume(l)
        if (i < 0) return
        // 一行只有 `[段]` 的：段名（TOML、INI）。
        if (i == lineStart && l.has(Language.SECTIONS)) {
            var a = lineStart
            var b = lineEnd
            while (a < b && s[a].isWhitespace()) a++
            while (b > a && s[b - 1].isWhitespace()) b--
            if (b - a >= 2 && s[a] == '[' && s[b - 1] == ']') {
                out.add(a, b, Tok.TYPE)
                return
            }
        }
        var inTag = false
        val variables = l.has(Language.VARIABLES)
        while (i < lineEnd) {
            // 双引号里的变量会展开（shell、PHP）：字符串里的 `$名字` 单独着色。
            if (variables && s[i] == '"') {
                i = interpolated(i)
                continue
            }
            val end = token(l, i, inTag)
            if (end == TAG_OPEN) {
                inTag = true
                val skip = if (s[i + 1] == '/') 2 else 1
                out.add(i, i + skip, Tok.OPERATOR)
                i += skip
                continue
            }
            if (end == TAG_CLOSE) {
                inTag = false
                out.add(i, i + 1, Tok.OPERATOR)
                i++
                continue
            }
            if (end < 0) {
                // 到行尾都是它（注释、没收尾的块注释和三引号字符串）。
                out.add(i, lineEnd, if (state == TRIPLE_DOUBLE || state == TRIPLE_SINGLE) Tok.STRING else Tok.COMMENT)
                return
            }
            out.add(i, end, kind)
            i = end
        }
    }

    /** 接上一行没收尾的块注释、三引号字符串：交回接完以后从哪接着认；整行都是的交回 -1。 */
    private fun resume(l: Language): Int {
        val close: String
        val k: Int
        when (state) {
            CODE -> return lineStart
            COMMENT -> {
                close = l.block?.second.orEmpty()
                k = Tok.COMMENT
            }
            else -> {
                close = if (state == TRIPLE_DOUBLE) "\"\"\"" else "'''"
                k = Tok.STRING
            }
        }
        val at = if (close.isEmpty()) -1 else find(close, lineStart)
        if (at < 0) {
            out.add(lineStart, lineEnd, k)
            return -1
        }
        val stop = at + close.length
        out.add(lineStart, stop, k)
        state = CODE
        return stop
    }

    /**
     * 从 [i] 起的一样东西：交回它到哪（不含），种类放进 [kind]；到行尾都是它的交回 -1（顺手记下跨行），标签的 `<`、`>` 交回
     * [TAG_OPEN]、[TAG_CLOSE]。
     */
    private fun token(l: Language, i: Int, inTag: Boolean): Int {
        val c = s[i]
        val prev = if (i > lineStart) s[i - 1] else null
        l.block?.let { (open, close) ->
            if (startsAt(open, i)) {
                val at = find(close, i + open.length)
                if (at < 0) {
                    state = COMMENT
                    return -1
                }
                kind = Tok.COMMENT
                return at + close.length
            }
        }
        val attribute = l.has(Language.ATTRIBUTES) && (startsAt("#[", i) || startsAt("#![", i))
        // `#` 当注释的，要在一行开头或空白后面（`a#b` 不是注释）。
        val spaced = l.comment != "#" || prev == null || prev.isWhitespace()
        if (l.comment.isNotEmpty() && startsAt(l.comment, i) && spaced && !attribute) return -1
        if (attribute) {
            kind = Tok.MACRO
            return bracketEnd(i)
        }
        val next = if (i + 1 < lineEnd) s[i + 1] else null
        // 预处理指令：一行打头（前面只有空白）的 `#名字`。
        if (c == '#' && l.has(Language.PREPROCESSOR) && prevSolid(i) == null && next != null && isWord(next)) {
            kind = Tok.MACRO
            return wordEnd(i + 1)
        }
        if (c == '@' && l.has(Language.DECORATORS) && next != null && isWord(next)) {
            kind = Tok.MACRO
            return wordEnd(i + 1)
        }
        if (c == '$' && l.has(Language.VARIABLES)) {
            kind = Tok.MACRO
            return variableEnd(i)
        }
        if (l.has(Language.TAGS)) {
            if (c == '<' && next != null && (isWord(next) || next == '/')) return TAG_OPEN
            if (inTag && c == '>') return TAG_CLOSE
        }
        return literal(l, i, c, prev, inTag)
    }

    /** 字符串、数字、参数、名字、运算符；都不是的一个字原样。 */
    private fun literal(l: Language, i: Int, c: Char, prev: Char?, inTag: Boolean): Int {
        if (l.has(Language.TRIPLE_QUOTES) && (startsAt("\"\"\"", i) || startsAt("'''", i))) {
            val close = if (c == '"') "\"\"\"" else "'''"
            val at = find(close, i + 3)
            if (at < 0) {
                state = if (c == '"') TRIPLE_DOUBLE else TRIPLE_SINGLE
                return -1
            }
            kind = Tok.STRING
            return at + 3
        }
        val quote = c == '"' || (c == '\'' && l.has(Language.SINGLE_QUOTES)) || (c == '`' && l.has(Language.BACKTICKS))
        if (quote) {
            val end = stringEnd(i, c)
            kind = if (keyHere(l, i, end)) Tok.PROPERTY else Tok.STRING
            return end
        }
        if (c in '0'..'9' && !(prev != null && isWord(prev))) {
            var j = i
            while (j < lineEnd && s[j].let { it in '0'..'9' || it in 'a'..'z' || it in 'A'..'Z' || it == '.' || it == '_' }) j++
            kind = Tok.NUMBER
            return j
        }
        if (c == '-' && l.has(Language.FLAGS) && (prev == null || prev.isWhitespace()) &&
            i + 1 < lineEnd && s[i + 1].let { it == '-' || it.isLetter() }
        ) {
            var j = i
            while (j < lineEnd && !s[j].isWhitespace() && s[j] != '=') j++
            kind = Tok.PARAMETER
            return j
        }
        if (isWord(c)) return word(l, i, wordEnd(i), inTag)
        if (isOperator(c)) {
            var j = i
            while (j < lineEnd && isOperator(s[j])) j++
            kind = Tok.OPERATOR
            return j
        }
        kind = Tok.PLAIN
        return i + 1
    }

    /** 一个名字：宏、键、关键字、类型、常量、函数，照这个先后认。交回到哪（宏带上 `!`）。 */
    private fun word(l: Language, i: Int, end: Int, inTag: Boolean): Int {
        val bang = end < lineEnd && s[end] == '!' && !(end + 1 < lineEnd && s[end + 1] == '=')
        if (bang && l.has(Language.MACROS)) {
            kind = Tok.MACRO
            return end + 1
        }
        val next = nextSolid(end)
        if ((inTag && next == '=') || keyHere(l, i, end)) {
            kind = Tok.PROPERTY
            return end
        }
        // 标签名：紧跟在 `<`、`</` 后面的。
        if (inTag && prevSolid(i).let { it == '<' || it == '/' }) {
            kind = Tok.KEYWORD
            return end
        }
        val w = s.substring(i, end)
        // 常量先于关键字：有的语言的关键字表里也写着 `true`、`None`。
        kind = when {
            w in l.constants -> Tok.CONSTANT
            l.isKeyword(w) -> Tok.KEYWORD
            w in l.types -> Tok.TYPE
            shouting(w) -> Tok.CONSTANT
            next == '(' -> Tok.FUNCTION
            l.has(Language.CAPITAL_TYPES) && capitalized(w) -> Tok.TYPE
            else -> Tok.PLAIN
        }
        return end
    }

    /** `[i, end)` 这个名字、字符串是不是键：语言认键，它在一行开头（或 `{`、`,`、`-` 后面），后面紧跟键的记号。 */
    private fun keyHere(l: Language, i: Int, end: Int): Boolean {
        if (l.keys.isEmpty()) return false
        val p = prevSolid(i)
        val opens = p == null || p == '{' || p == ',' || p == '-'
        val next = nextSolid(end)
        return opens && next != null && next in l.keys && !(end + 1 < lineEnd && s[end + 1] == ':')
    }

    /** 从 [i] 起的双引号字符串，里面的变量单独着色；交回字符串之后在哪。 */
    private fun interpolated(i: Int): Int {
        val end = stringEnd(i, '"')
        var from = i
        var j = i + 1
        while (j < end) {
            when {
                s[j] == '\\' -> j += 2
                s[j] == '$' && j + 1 < end -> {
                    out.add(from, j, Tok.STRING)
                    val stop = minOf(variableEnd(j), end)
                    out.add(j, stop, Tok.MACRO)
                    from = stop
                    j = maxOf(stop, j + 1)
                }
                else -> j++
            }
        }
        out.add(from, end, Tok.STRING)
        return end
    }

    /** 字符串到哪结束：下一个没被反斜杠转义的同样的引号之后；没有的到行尾。 */
    private fun stringEnd(start: Int, quote: Char): Int {
        var i = start + 1
        while (i < lineEnd) {
            val c = s[i]
            when {
                c == '\\' -> i += 2
                c == quote -> return i + 1
                else -> i++
            }
        }
        return lineEnd
    }

    /** `#[…]`、`#![…]` 到哪结束：方括号配平；没配平的到行尾。 */
    private fun bracketEnd(i: Int): Int {
        var depth = 0
        for (j in i until lineEnd) {
            when (s[j]) {
                '[' -> depth++
                ']' -> {
                    depth--
                    if (depth == 0) return j + 1
                }
            }
        }
        return lineEnd
    }

    /** `$名字`、`${…}`、`$(…)`、`$1`、`$?` 到哪结束。 */
    private fun variableEnd(i: Int): Int {
        if (i + 1 >= lineEnd) return i + 1
        val c = s[i + 1]
        return when {
            c == '{' || c == '(' -> {
                val close = if (c == '{') '}' else ')'
                var j = i + 2
                while (j < lineEnd && s[j] != close) j++
                if (j < lineEnd) j + 1 else lineEnd
            }
            isWord(c) -> wordEnd(i + 1)
            c == '@' || c == '#' || c == '?' || c == '*' || c == '!' || c == '$' || c == '-' -> i + 2
            else -> i + 1
        }
    }

    private fun wordEnd(i: Int): Int {
        var j = i
        while (j < lineEnd && isWord(s[j])) j++
        return j
    }

    private fun nextSolid(i: Int): Char? {
        var j = i
        while (j < lineEnd) {
            if (!s[j].isWhitespace()) return s[j]
            j++
        }
        return null
    }

    private fun prevSolid(i: Int): Char? {
        var j = i - 1
        while (j >= lineStart) {
            if (!s[j].isWhitespace()) return s[j]
            j--
        }
        return null
    }

    private fun startsAt(token: String, i: Int): Boolean = i + token.length <= lineEnd && s.startsWith(token, i)

    /** 这一行里从 [from] 起 [token] 在哪；没有的是 -1（不往这一行后面找）。 */
    private fun find(token: String, from: Int): Int {
        var j = from
        val last = lineEnd - token.length
        while (j <= last) {
            if (s.startsWith(token, j)) return j
            j++
        }
        return -1
    }

    companion object {
        const val CODE = 0
        const val COMMENT = 1
        const val TRIPLE_DOUBLE = 2
        const val TRIPLE_SINGLE = 3

        private const val TAG_OPEN = -2
        private const val TAG_CLOSE = -3

        fun isWord(c: Char): Boolean = c.isLetterOrDigit() || c == '_'

        fun isOperator(c: Char): Boolean = when (c) {
            '=', '+', '-', '*', '/', '%', '<', '>', '!', '&', '|', '^', '~', '?', ':' -> true
            else -> false
        }

        /**
         * 全大写的名字（至少两个字、有大写字母、没有小写）：当常量。终端写的是「有字母」，汉字、假名是字母又不分大小写，中文的名字
         * （`val 名字 = …`）就整个成了常量的颜色；这里改成要有大写字母。
         */
        fun shouting(w: String): Boolean = w.length >= 2 && w.any { it.isUpperCase() } && w.none { it.isLowerCase() }

        /** 大写开头、带小写的名字：当类型。 */
        fun capitalized(w: String): Boolean = w.first().isUpperCase() && w.any { it.isLowerCase() }
    }
}
