package io.github.miyu_agent.litemiyu.engine

import java.util.Locale

/**
 * 列表里打字筛的模糊搜索：照终端 lm2-ui `fuzzy.rs`（核心 db049de）原样搬的，同一套打分，测试 `FuzzyTest` 是它的单元测试一条条搬过来的。
 *
 * 规矩（照它的文件头）：不分大小写；打的字照先后出现就算对上，不必挨着（`opus4` 对得上 `claude-opus-4`）；有空格的拆成几段，每段都要
 * 对上，可以落在不同的字段里（`cl op`）。越挨着、越落在词头、越靠前的分越高。照先后对不上的一段，还可以切成几截、每截至少两个字、
 * 各自原样出现，先后不限（`clinedeepseek` 搜得到 `clinepass/deepseek-v4.1-flash`），分数比照先后对上的低。标点不算要找的字（搜
 * `opus5.5` 找得到 `claude-opus-5-5`）：打的字只留字母、数字（照 Unicode，汉字算），只有标点的一段不算；字段里的标点照旧算词头，
 * 两个对上的字中间只隔着标点的不扣分，也不当挨着加分。超过 64 个字的一段不切开找（粘进很长的一段时不卡）。
 *
 * 和 Rust 对齐的地方：一个「字」是一个码点（Rust 的 `char`），不是 UTF-16 的一格（表情是两格）；[marks] 交回的也是第几个码点，画的时候
 * 用 [utf16] 换成字符串里的位置。空白照 Unicode 的 White_Space（Rust `split_whitespace`），字母、数字照 Alphabetic 加 Nd/Nl/No
 * （Rust `is_alphanumeric`），小写照整个映射取（Rust `to_lowercase`）。
 */
object Fuzzy {
    /** 切开的一截至少几个字：一个字的不算，不然随便几个字母乱序都对得上。 */
    private const val PIECE = 2

    /** 每多切一刀扣的分：切开的总排在照先后对上的后面。 */
    private const val SPLIT = 20L

    /** 超过这么多个字的一段不切开找，只认照先后对上的。 */
    private const val PIECES_UP_TO = 64

    /** 只给测试数：切截的内层走了几步（终端测试里的 `PIECE_STEPS`）。 */
    @Volatile
    internal var pieceSteps = 0L

    /** 筛并排：对不上的拿掉，照分数从高到低，同分的照原来的先后。空的（全是空白的）[query] 原样交回。 */
    fun <T> rank(query: String, items: List<T>, fields: (T) -> List<String>): List<T> {
        if (isBlank(query)) return items
        val terms = terms(query)
        val scored = ArrayList<Pair<Long, Int>>()
        for ((i, item) in items.withIndex()) {
            val s = scoreTerms(terms, fields(item)) ?: continue
            scored += s to i
        }
        scored.sortWith(compareByDescending<Pair<Long, Int>> { it.first }.thenBy { it.second })
        return scored.map { items[it.second] }
    }

    /** 只筛、不排（终端设置页里供应商和模型那两栏、选默认模型的 `hit`）：照原来的先后留对得上的。空的原样交回。 */
    fun <T> keep(query: String, items: List<T>, fields: (T) -> List<String>): List<T> {
        if (query.isEmpty()) return items
        val terms = terms(query)
        return items.filter { scoreTerms(terms, fields(it)) != null }
    }

    /** [query] 和这几个字段的分：每一段取它最对得上的那个字段，加起来；有一段哪个字段都对不上是 null。空的 [query] 是 0。 */
    fun score(query: String, fields: List<String>): Long? = scoreTerms(terms(query), fields)

    /** 比「名字对不对得上」用的样子：同搜索的比法，不分大小写，只留字母、数字。 */
    fun key(text: String): String {
        val sb = StringBuilder()
        for (t in terms(text)) for (cp in t) sb.appendCodePoint(cp)
        return sb.toString()
    }

    /** [query] 在 [field] 这一个字段里对上的字（第几个码点，从小到大，不重复）：列表里把它们换个颜色。 */
    fun marks(query: String, field: String): List<Int> {
        val text = field.codePoints().toArray()
        val lower = lowerEach(text)
        val out = sortedSetOf<Int>()
        for (term in terms(query)) {
            val m = termMatch(term, text, lower)
            if (m != null) m.hits.forEach { out += it } else out += pieceMarks(term, lower)
        }
        return out.toList()
    }

    /** 第几个码点（[marks] 交回的）换成 [field] 里 UTF-16 的位置。 */
    fun utf16(field: String, codePoint: Int): Int = field.offsetByCodePoints(0, codePoint)

    private class F(val text: IntArray, val lower: IntArray)

    private class Match(val score: Long, val hits: IntArray)

    private fun scoreTerms(terms: List<IntArray>, fields: List<String>): Long? {
        val fs = fields.map { val t = it.codePoints().toArray(); F(t, lowerEach(t)) }
        var sum = 0L
        for (term in terms) {
            var best: Long? = null
            for (f in fs) {
                val s = termMatch(term, f.text, f.lower)?.score ?: continue
                if (best == null || s > best) best = s
            }
            sum += best ?: pieces(term, fs) ?: return null
        }
        return sum
    }

    /** 打的字照空格拆成的几段，每段只留字母、数字（小写）；只有标点的一段不算。 */
    private fun terms(query: String): List<IntArray> {
        val out = ArrayList<IntArray>()
        var cur = ArrayList<Int>()
        var i = 0
        fun flush() {
            if (cur.isNotEmpty()) out += cur.toIntArray()
            cur = ArrayList()
        }
        while (i < query.length) {
            val cp = query.codePointAt(i)
            i += Character.charCount(cp)
            when {
                isWhitespace(cp) -> flush()
                isAlphanumeric(cp) -> lowerAll(cp).forEach { cur += it }
            }
        }
        flush()
        return out
    }

    /** `c` 是不是一个词的开头：最前面，或者前一个是分隔的符号、从小写到大写、从 ASCII 到别的。 */
    private fun boundary(prev: Int, c: Int): Boolean {
        if (prev < 0) return true
        return prev in SEPARATORS ||
            (Character.isLowerCase(prev) && Character.isUpperCase(c)) ||
            ((prev < 0x80) != (c < 0x80))
    }

    /** 一段在一个字段里的分和对上的那几个字：从每一个能起头的地方往后贪心地找，取最好的。 */
    private fun termMatch(term: IntArray, text: IntArray, lower: IntArray): Match? {
        if (term.isEmpty()) return null
        val first = term[0]
        var best: Match? = null
        for (start in lower.indices) {
            if (lower[start] != first) continue
            var at = start
            var score = 0L
            var last = -1
            val hits = IntArray(term.size)
            var ok = true
            for ((k, want) in term.withIndex()) {
                var found = -1
                var i = at
                while (i < lower.size) {
                    if (lower[i] == want) {
                        found = i
                        break
                    }
                    i++
                }
                if (found < 0) {
                    ok = false
                    break
                }
                score += 1
                if (boundary(if (found > 0) text[found - 1] else -1, text[found])) score += 8
                // 挨着的加分；中间只隔着标点的不扣分（`55` 对 `5-5`），隔着字母、数字的照隔了几个扣分
                if (last >= 0) {
                    if (found == last + 1) {
                        score += 12
                    } else {
                        var gap = 0
                        for (j in last + 1 until found) if (isAlphanumeric(text[j])) gap++
                        score -= minOf(gap, 8)
                    }
                }
                last = found
                hits[k] = found
                at = found + 1
            }
            if (!ok) break
            // 越靠前越好：起头每晚一格扣一点，最多扣 10。
            score -= minOf(start, 10)
            if (best == null || score > best.score) best = Match(score, hits)
        }
        return best
    }

    /** 切开对上的一段：从前往后取最长的、原样出现在这个字段里的一截（至少 [PIECE] 个字），标上它出现的地方。 */
    private fun pieceMarks(term: IntArray, lower: IntArray): List<Int> {
        val out = ArrayList<Int>()
        if (term.size > PIECES_UP_TO) return out
        var from = 0
        while (from + PIECE <= term.size) {
            var to = term.size
            var at = -1
            while (to >= from + PIECE) {
                at = indexOf(lower, term, from, to)
                if (at >= 0) break
                to--
            }
            if (at >= 0) {
                for (j in at until at + (to - from)) out += j
                from = to
            } else {
                from += 1
            }
        }
        return out
    }

    /** 一段照先后对不上时：切成几截，每截至少 [PIECE] 个字、原样出现在某个字段里（先后不限），交回切法里分最高的；切不成是 null。 */
    private fun pieces(term: IntArray, fields: List<F>): Long? {
        if (term.size > PIECES_UP_TO) return null
        fun piece(from: Int, to: Int): Long? {
            val part = term.copyOfRange(from, to)
            var best: Long? = null
            for (f in fields) {
                if (indexOf(f.lower, part, 0, part.size) < 0) continue
                val s = termMatch(part, f.text, f.lower)?.score ?: continue
                if (best == null || s > best) best = s
            }
            return best
        }
        // best[i]：前 i 个字切好的最高分。
        val best = arrayOfNulls<Long>(term.size + 1)
        best[0] = 0L
        for (to in PIECE..term.size) {
            var m: Long? = null
            for (from in 0..to - PIECE) {
                pieceSteps++
                val b = best[from] ?: continue
                val p = piece(from, to) ?: continue
                val v = b + p - SPLIT
                if (m == null || v > m) m = v
            }
            best[to] = m
        }
        return best[term.size]
    }

    /** [term] 的第 [from]..<[to] 个字在 [hay] 里原样第一次出现的地方；没有是 -1。 */
    private fun indexOf(hay: IntArray, term: IntArray, from: Int, to: Int): Int {
        val n = to - from
        if (n == 0) return 0
        var i = 0
        while (i + n <= hay.size) {
            var j = 0
            while (j < n && hay[i + j] == term[from + j]) j++
            if (j == n) return i
            i++
        }
        return -1
    }

    /** 每个字的小写（整个映射的第一个字，同 Rust `c.to_lowercase().next()`）。 */
    private fun lowerEach(text: IntArray): IntArray = IntArray(text.size) { lowerAll(text[it])[0] }

    /** 一个字整个的小写（Rust `char::to_lowercase`：`İ` 是两个字）。 */
    private fun lowerAll(cp: Int): IntArray = when {
        cp < 0x80 -> intArrayOf(if (cp in 'A'.code..'Z'.code) cp + 32 else cp)
        else -> String(Character.toChars(cp)).lowercase(Locale.ROOT).codePoints().toArray()
    }

    /** Rust `char::is_alphanumeric`：Alphabetic，或者数（Nd、Nl、No）。 */
    private fun isAlphanumeric(cp: Int): Boolean {
        if (cp < 0x80) return cp in '0'.code..'9'.code || cp in 'a'.code..'z'.code || cp in 'A'.code..'Z'.code
        if (Character.isAlphabetic(cp)) return true
        return when (Character.getType(cp).toByte()) {
            Character.DECIMAL_DIGIT_NUMBER, Character.LETTER_NUMBER, Character.OTHER_NUMBER -> true
            else -> false
        }
    }

    /** Unicode 的 White_Space（Rust `char::is_whitespace`；Java 的 `isWhitespace` 不算不换行的空格，不一样）。 */
    private fun isWhitespace(cp: Int): Boolean = when (cp) {
        in 0x09..0x0D, 0x20, 0x85, 0xA0, 0x1680, in 0x2000..0x200A, 0x2028, 0x2029, 0x202F, 0x205F, 0x3000 -> true
        else -> false
    }

    private fun isBlank(s: String): Boolean {
        var i = 0
        while (i < s.length) {
            val cp = s.codePointAt(i)
            if (!isWhitespace(cp)) return false
            i += Character.charCount(cp)
        }
        return true
    }

    private val SEPARATORS = intArrayOf(' '.code, '-'.code, '_'.code, '/'.code, '.'.code, ':'.code, 0xB7, '('.code, '['.code, '@'.code, '#'.code).toSet()
}
