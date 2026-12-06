package io.github.miyu_agent.litemiyu.markdown.code

/**
 * 一块代码着好的色：不可变的快照（[CodeColoring.update] 交出来以后不会再变），界面照它画。
 * 一行一行：第 k 行是原文的 `[lineStart(k), lineEnd(k))`，它的段用 [forEachSpan] 取（位置是整段原文里的）。行数同
 * `text.split('\n')`：末尾没有换行的那一行也算（流式时还在长的那一行）。
 */
class Colored internal constructor(
    val text: String,
    private val starts: IntArray,
    private val spanAt: IntArray,
    private val spans: IntArray,
    private val done: Int,
    private val tail: IntArray,
) {
    val lineCount: Int get() = done + 1

    fun lineStart(k: Int): Int = starts[k]

    fun lineEnd(k: Int): Int = if (k < done) starts[k + 1] - 1 else text.length

    /** 第 [k] 行的每一段（从、到、[Tok] 的哪一种），从左到右。 */
    inline fun forEachSpan(k: Int, f: (start: Int, end: Int, kind: Int) -> Unit) {
        val arr = spanArray(k)
        var i = spanFrom(k)
        val to = spanTo(k)
        while (i < to) {
            f(arr[i], arr[i + 1], arr[i + 2])
            i += 3
        }
    }

    fun spanArray(k: Int): IntArray = if (k < done) spans else tail
    fun spanFrom(k: Int): Int = if (k < done) spanAt[k] else 0
    fun spanTo(k: Int): Int = if (k < done) spanAt[k + 1] else tail.size
}

/**
 * 一块代码的着色，跟着流式往后长：只给新来的部分分词。写完的行（后面跟了换行的）分一次就记下来，连同这一行末尾的状态（块注释、
 * 三引号字符串接到下一行）；下一次原文变长了，从记下的最后一行接着分；还没写完的最后一行每次重分（只有一行）。原文前面写完的部分
 * 变了（不是接着长的，比如这一格换了一块代码）就从头分。
 */
class CodeColoring(val lang: Language) {
    /** 最近一次交进来的原文。 */
    var text: String = ""
        private set

    /** 写完的行有几行、它们一共多少个字（含换行，也就是还没写完的那一行从哪开始）、分完它们以后走到哪了。 */
    private var done = 0
    private var doneChars = 0
    private val highlighter = Highlighter(lang)

    private var starts = IntArray(64)
    private var spanAt = IntArray(64)
    private var spans = Spans(64)
    private var last: Colored? = null

    /** [next] 是不是接着最近这一份长的（写完的那些行一字不差）。 */
    fun continues(next: String): Boolean = next.length >= doneChars && next.regionMatches(0, text, 0, doneChars)

    /** 交进新的原文，交回着好的色。和上一次一样的直接交回上一次的。 */
    fun update(next: String): Colored {
        last?.let { if (next == text) return it }
        if (!continues(next)) reset()
        text = next
        var at = doneChars
        while (true) {
            val nl = next.indexOf('\n', at)
            if (nl < 0) break
            highlighter.line(next, at, nl, spans)
            done++
            doneChars = nl + 1
            at = doneChars
            starts = ensure(starts, done + 1)
            spanAt = ensure(spanAt, done + 1)
            starts[done] = doneChars
            spanAt[done] = spans.size
        }
        // 还没写完的那一行：用一份状态的拷贝分，不记进去（下一次它长了重分）。
        val keep = highlighter.state
        val tailSpans = Spans(8)
        highlighter.line(next, doneChars, next.length, tailSpans)
        highlighter.state = keep
        val c = Colored(next, starts, spanAt, spans.data, done, tailSpans.data.copyOf(tailSpans.size))
        last = c
        return c
    }

    /** 从头分：换新的数组（交出去的快照还拿着旧的，不能改）。 */
    private fun reset() {
        done = 0
        doneChars = 0
        highlighter.state = Highlighter.CODE
        starts = IntArray(64)
        spanAt = IntArray(64)
        spans = Spans(64)
        last = null
    }

    private fun ensure(a: IntArray, n: Int): IntArray = if (n < a.size) a else a.copyOf(maxOf(a.size * 2, n + 1))
}

/**
 * 最近着过色的几块代码（主线程用）。同一块再画（滚出屏幕又滚回来、流式长完换成定下来的那一份）直接拿上次的结果，不重分；
 * 正在长的那一块找到它上一次的那一份接着分。同 miyu-web `highlight.js` 的缓存（48 块），这里留 [MAX] 块。
 */
object CodeColorings {
    const val MAX = 16
    private val recent = ArrayList<CodeColoring>()

    fun of(lang: Language, text: String): Colored {
        var best: CodeColoring? = null
        for (c in recent) {
            if (c.lang !== lang) continue
            if (c.text.length == text.length && c.text == text) {
                best = c
                break
            }
            if (c.continues(text) && (best == null || c.text.length > best.text.length)) best = c
        }
        val c = best ?: CodeColoring(lang)
        recent.remove(c)
        recent.add(c)
        if (recent.size > MAX) recent.removeAt(0)
        return c.update(text)
    }

    /** 清掉（测试用）。 */
    fun clear() = recent.clear()
}
