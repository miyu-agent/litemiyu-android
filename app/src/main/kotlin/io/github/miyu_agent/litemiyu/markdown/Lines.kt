package io.github.miyu_agent.litemiyu.markdown

/** 认一行是哪种块的开头。都是只看这一行（表格看两行）的纯函数。 */
internal object Lines {
    class Fence(val char: Char, val length: Int, val indent: Int, val info: String?)

    class Marker(
        val indent: Int,
        val ordered: Boolean,
        val number: Int,
        val bullet: Char,
        val contentIndent: Int,
        val content: String,
    )

    private val QUOTE = Regex("^ {0,3}> ?(.*)$")
    private val BULLET = Regex("^( *)([-*+])([ \\t]+(.*)|$)")
    private val ORDERED = Regex("^( *)(\\d{1,9})([.)])([ \\t]+(.*)|$)")
    private val SETEXT_1 = Regex("^ {0,3}=+[ \\t]*$")
    private val SETEXT_2 = Regex("^ {0,3}-+[ \\t]*$")
    private val TASK = Regex("^\\[([ xX])][ \\t]+(.*)$")

    fun indent(line: String): Int {
        var n = 0
        for (c in line) {
            when (c) {
                ' ' -> n++
                '\t' -> n += 4 - n % 4
                else -> return n
            }
        }
        return n
    }

    /** 去掉行首至多 [count] 列的缩进（制表符照四列算）。 */
    fun dropIndent(line: String, count: Int): String {
        var col = 0
        var i = 0
        while (i < line.length && col < count) {
            when (line[i]) {
                ' ' -> col++
                '\t' -> col += 4 - col % 4
                else -> return line.substring(i)
            }
            i++
        }
        return line.substring(i)
    }

    fun fence(line: String): Fence? {
        val indent = indent(line)
        if (indent > 3) return null
        val t = line.trimStart()
        val c = t.firstOrNull() ?: return null
        if (c != '`' && c != '~') return null
        val len = t.takeWhile { it == c }.length
        if (len < 3) return null
        val info = t.substring(len).trim()
        if (c == '`' && '`' in info) return null
        return Fence(c, len, indent, info.split(' ', '\t').firstOrNull()?.takeIf { it.isNotEmpty() })
    }

    fun closesFence(line: String, fence: Fence): Boolean {
        if (indent(line) > 3) return false
        val t = line.trim()
        return t.length >= fence.length && t.all { it == fence.char }
    }

    // 下面几个认法不用正则：带回溯引用、重复分组的正则在几万个字的行上会把栈用完。

    fun heading(line: String): Pair<Int, String>? {
        if (indent(line) > 3) return null
        val t = line.trimStart()
        var level = 0
        while (level < t.length && t[level] == '#') level++
        if (level !in 1..6) return null
        if (level < t.length && t[level] != ' ' && t[level] != '\t') return null
        var content = t.substring(level).trim()
        // 结尾的一串 #（前面有空白，或者整行只有 #）不算标题的字。
        val hashes = content.length - content.trimEnd('#').length
        if (hashes > 0) {
            val before = content.length - hashes
            if (before == 0) content = "" else if (content[before - 1] == ' ' || content[before - 1] == '\t') {
                content = content.substring(0, before).trimEnd()
            }
        }
        return level to content
    }

    fun isRule(line: String): Boolean {
        if (indent(line) > 3) return false
        var mark = ' '
        var count = 0
        for (c in line) {
            when (c) {
                ' ', '\t' -> Unit
                '-', '*', '_' -> {
                    if (mark == ' ') mark = c else if (c != mark) return false
                    count++
                }
                else -> return false
            }
        }
        return count >= 3
    }

    fun quote(line: String): String? = QUOTE.matchEntire(line)?.groupValues?.get(1)

    fun listMarker(line: String): Marker? {
        if (isRule(line)) return null
        BULLET.matchEntire(line)?.let { m ->
            val indent = indent(m.groupValues[1])
            return marker(indent, false, 0, m.groupValues[2][0], m.groupValues[2].length, m.groupValues[3], m.groupValues[4])
        }
        ORDERED.matchEntire(line)?.let { m ->
            val indent = indent(m.groupValues[1])
            val width = m.groupValues[2].length + 1
            val number = m.groupValues[2].toIntOrNull() ?: return null
            return marker(indent, true, number, m.groupValues[3][0], width, m.groupValues[4], m.groupValues[5])
        }
        return null
    }

    private fun marker(
        indent: Int,
        ordered: Boolean,
        number: Int,
        bullet: Char,
        width: Int,
        spaced: String,
        content: String,
    ): Marker {
        val gap = spaced.length - content.length
        // 标记后面空了五格以上的，照规范只算一格（多的算内容的缩进）。
        val pad = if (gap in 1..4) gap else 1
        val text = if (gap > 4) " ".repeat(gap - 1) + content else content
        return Marker(indent, ordered, number, bullet, indent + width + pad, text)
    }

    /** `[ ] 文字`、`[x] 文字`：交回勾没勾和去掉勾以后的字；不是任务项的交回 null 和原字。 */
    fun task(first: String): Pair<Boolean?, String> {
        val m = TASK.matchEntire(first) ?: return null to first
        return (m.groupValues[1] != " ") to m.groupValues[2]
    }

    /** 表格的分隔行：每一格是 `:?-+:?`，格之间用 `|` 分开。 */
    fun isDelimiter(line: String): Boolean {
        if (indent(line) > 3 || '-' !in line) return false
        return cells(line).all { cell ->
            val c = cell.trim().removePrefix(":").removeSuffix(":")
            c.isNotEmpty() && c.all { it == '-' }
        }
    }

    /** 第 [i] 行是表格的表头：它有 `|`，下一行是分隔行，两行的格数一样。 */
    fun tableStart(lines: List<String>, i: Int): Boolean {
        if (i + 1 >= lines.size) return false
        val head = lines[i]
        if ('|' !in head || !isDelimiter(lines[i + 1])) return false
        return cells(head).size == cells(lines[i + 1]).size
    }

    /** 一行表格切成格：去掉两头的 `|`，按没有转义、不在行内代码里的 `|` 切。 */
    fun cells(line: String): List<String> {
        var t = line.trim()
        if (t.startsWith("|")) t = t.substring(1)
        if (t.endsWith("|") && !t.endsWith("\\|")) t = t.substring(0, t.length - 1)
        val out = ArrayList<String>()
        val cur = StringBuilder()
        var code = false
        var i = 0
        while (i < t.length) {
            val c = t[i]
            when {
                c == '\\' && i + 1 < t.length && t[i + 1] == '|' -> {
                    cur.append('|'); i++
                }
                c == '`' -> {
                    code = !code; cur.append(c)
                }
                c == '|' && !code -> {
                    out.add(cur.toString()); cur.setLength(0)
                }
                else -> cur.append(c)
            }
            i++
        }
        out.add(cur.toString())
        return out
    }

    /** 段落下一行是 `===`（一级）、`---`（二级）的，段落变成标题；不是的交回 0。 */
    fun setext(line: String): Int = when {
        SETEXT_1.matches(line) -> 1
        SETEXT_2.matches(line) -> 2
        else -> 0
    }

    /** 这一行能不能打断一段正文：围栏、标题、分隔线、引用、带内容的项目符号、从 1 开始的编号。 */
    fun interruptsParagraph(line: String): Boolean {
        if (startsBlock(line)) return true
        val m = listMarker(line) ?: return false
        return m.content.isNotBlank() && (!m.ordered || m.number == 1)
    }

    /** 不看上下文就认得出的块的开头：围栏、标题、分隔线、引用。 */
    fun startsBlock(line: String): Boolean =
        fence(line) != null || heading(line) != null || isRule(line) || quote(line) != null
}
