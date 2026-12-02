package io.github.miyu_agent.litemiyu.markdown

/** 一块和它在原文里从哪一行开始（流式时从最后一块的开头接着解析）。 */
internal class Located(val block: MdBlock, val startLine: Int)

/**
 * 块的解析：按行往下走，每一块只看自己的行。一块后面出现了别的块，它就再也不会变（只往后加字时）；所以流式时只要从
 * 最后一块的开头重新解析（[MarkdownStream]）。
 *
 * 不做缩进代码块（四个空格开头的行当普通段落）：模型的回答里缩进多半是排版，不是代码。
 */
object BlockParser {
    private const val MAX_DEPTH = 12

    fun parse(text: String): List<MdBlock> = parseLines(splitLines(text), 0).map { it.block }

    internal fun splitLines(text: String): List<String> = text.split('\n').map { it.removeSuffix("\r") }

    internal fun parseLines(lines: List<String>, depth: Int): List<Located> {
        val out = ArrayList<Located>()
        var i = 0
        val n = lines.size
        while (i < n) {
            val line = lines[i]
            if (line.isBlank()) {
                i++
                continue
            }
            val start = i
            if (depth > MAX_DEPTH) {
                // 嵌套太深（奇怪的输入）：剩下的整段当文字。
                out.add(Located(MdBlock.Paragraph(listOf(Inline.Text(lines.subList(i, n).joinToString("\n")))), start))
                break
            }
            val fence = Lines.fence(line)
            when {
                fence != null -> {
                    i = code(lines, i, fence, out)
                }
                Lines.heading(line) != null -> {
                    val (level, content) = Lines.heading(line)!!
                    out.add(Located(MdBlock.Heading(level, InlineParser.parse(content)), start))
                    i++
                }
                Lines.isRule(line) -> {
                    out.add(Located(MdBlock.Rule, start))
                    i++
                }
                Lines.quote(line) != null -> {
                    i = quote(lines, i, depth, out)
                }
                Lines.listMarker(line) != null -> {
                    i = list(lines, i, depth, out)
                }
                Lines.tableStart(lines, i) -> {
                    i = table(lines, i, out)
                }
                else -> {
                    i = paragraph(lines, i, out)
                }
            }
        }
        return out
    }

    private fun code(lines: List<String>, at: Int, fence: Lines.Fence, out: MutableList<Located>): Int {
        val body = StringBuilder()
        var i = at + 1
        var closed = false
        while (i < lines.size) {
            val l = lines[i]
            if (Lines.closesFence(l, fence)) {
                closed = true
                i++
                break
            }
            if (body.isNotEmpty() || i > at + 1) body.append('\n')
            // 围栏缩进了几格，代码的每一行就去掉至多几格。
            body.append(Lines.dropIndent(l, fence.indent))
            i++
        }
        out.add(Located(MdBlock.Code(fence.info, body.toString(), closed), at))
        return i
    }

    private fun quote(lines: List<String>, at: Int, depth: Int, out: MutableList<Located>): Int {
        val inner = ArrayList<String>()
        var i = at
        while (i < lines.size) {
            val l = lines[i]
            val q = Lines.quote(l)
            if (q != null) {
                inner.add(q)
            } else if (l.isNotBlank() && inner.isNotEmpty() && inner.last().isNotBlank() && !Lines.startsBlock(l)) {
                inner.add(l.trim()) // 懒惰的续行
            } else {
                break
            }
            i++
        }
        out.add(Located(MdBlock.Quote(parseLines(inner, depth + 1).map { it.block }), at))
        return i
    }

    private fun list(lines: List<String>, at: Int, depth: Int, out: MutableList<Located>): Int {
        val first = Lines.listMarker(lines[at])!!
        val items = ArrayList<ListItem>()
        var i = at
        var marker = first
        while (true) {
            val itemLines = ArrayList<String>()
            itemLines.add(marker.content)
            var j = i + 1
            while (j < lines.size) {
                val l = lines[j]
                if (l.isBlank()) {
                    itemLines.add("")
                    j++
                    continue
                }
                val indent = Lines.indent(l)
                if (indent >= marker.contentIndent) {
                    itemLines.add(Lines.dropIndent(l, marker.contentIndent))
                    j++
                    continue
                }
                if (Lines.listMarker(l) != null) break
                if (itemLines.last().isEmpty()) break
                if (Lines.startsBlock(l) || Lines.tableStart(lines, j)) break
                itemLines.add(l.trim()) // 懒惰的续行
                j++
            }
            // 末尾的空行不算这一项的。
            var end = j
            while (itemLines.size > 1 && itemLines.last().isEmpty()) {
                itemLines.removeAt(itemLines.size - 1)
            }
            val (task, firstLine) = Lines.task(itemLines[0])
            itemLines[0] = firstLine
            items.add(ListItem(parseLines(itemLines, depth + 1).map { it.block }, task))
            if (end >= lines.size) {
                i = end
                break
            }
            val next = Lines.listMarker(lines[end])
            if (next != null && next.ordered == first.ordered && next.indent < marker.contentIndent &&
                (next.ordered || next.bullet == first.bullet)
            ) {
                marker = next
                i = end
                continue
            }
            // 列表后面的空行跳过，交给下一块。
            while (end < lines.size && lines[end].isBlank()) end++
            i = end
            break
        }
        out.add(Located(MdBlock.ListBlock(if (first.ordered) first.number else null, items), at))
        return i
    }

    private fun table(lines: List<String>, at: Int, out: MutableList<Located>): Int {
        val header = Lines.cells(lines[at])
        val align = Lines.cells(lines[at + 1]).map { cell ->
            val c = cell.trim()
            when {
                c.startsWith(':') && c.endsWith(':') -> Align.CENTER
                c.endsWith(':') -> Align.RIGHT
                c.startsWith(':') -> Align.LEFT
                else -> Align.NONE
            }
        }
        val rows = ArrayList<List<List<Inline>>>()
        var i = at + 2
        while (i < lines.size) {
            val l = lines[i]
            if (l.isBlank() || '|' !in l || Lines.startsBlock(l)) break
            val cells = Lines.cells(l)
            rows.add(List(header.size) { k -> InlineParser.parse(cells.getOrElse(k) { "" }.trim()) })
            i++
        }
        out.add(
            Located(
                MdBlock.Table(header.map { InlineParser.parse(it.trim()) }, align, rows),
                at,
            ),
        )
        return i
    }

    private fun paragraph(lines: List<String>, at: Int, out: MutableList<Located>): Int {
        val text = ArrayList<String>()
        var i = at
        while (i < lines.size) {
            val l = lines[i]
            if (l.isBlank()) break
            if (text.isNotEmpty()) {
                val setext = Lines.setext(l)
                if (setext != 0) {
                    out.add(Located(MdBlock.Heading(setext, InlineParser.parse(text.joinToString("\n"))), at))
                    return i + 1
                }
                if (Lines.interruptsParagraph(l) || Lines.tableStart(lines, i)) break
            }
            text.add(l.trim())
            i++
        }
        out.add(Located(MdBlock.Paragraph(InlineParser.parse(text.joinToString("\n"))), at))
        return i
    }
}
