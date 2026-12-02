package io.github.miyu_agent.litemiyu.markdown

/**
 * 一条正在增长的回答：字只往后加（[append]），[blocks] 交回解析好的块。
 *
 * 只重解析最后一块：最后一块前面的块后面已经跟了别的块，往后加字不会再改它们（[BlockParser] 的约定），所以留着原来的对象，
 * 界面拿到的是同一个实例，不重排。解析只在 [blocks] 被调用、并且字变了以后做一次（Engine 每 50 毫秒取一次）。
 */
class MarkdownStream {
    private val text = StringBuilder()

    /** 定下来的块（最后一块之前的），和最后一块从原文的第几个字开始。 */
    private val settled = ArrayList<MdBlock>()
    private var tailStart = 0
    private var cached: List<MdBlock> = emptyList()
    private var dirty = false

    val length: Int get() = text.length

    fun append(piece: String) {
        if (piece.isEmpty()) return
        text.append(piece)
        dirty = true
    }

    fun text(): String = text.toString()

    fun blocks(): List<MdBlock> {
        if (!dirty) return cached
        dirty = false
        val tail = text.substring(tailStart)
        val lines = BlockParser.splitLines(tail)
        val parsed = BlockParser.parseLines(lines, 0)
        if (parsed.isEmpty()) {
            cached = settled.toList()
            return cached
        }
        // 新解析出来的块里，除了最后一块都定下来了：记进 settled，下一次从最后一块的开头接着解析。
        for (k in 0 until parsed.size - 1) settled.add(parsed[k].block)
        tailStart += offsetOfLine(tail, parsed.last().startLine)
        val out = ArrayList<MdBlock>(settled.size + 1)
        out.addAll(settled)
        out.add(parsed.last().block)
        cached = out
        return cached
    }

    private fun offsetOfLine(s: String, line: Int): Int {
        var at = 0
        repeat(line) {
            val nl = s.indexOf('\n', at)
            if (nl < 0) return s.length
            at = nl + 1
        }
        return at
    }
}
