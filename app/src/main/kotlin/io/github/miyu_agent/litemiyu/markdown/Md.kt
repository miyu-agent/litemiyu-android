package io.github.miyu_agent.litemiyu.markdown

/**
 * 解析好的 Markdown：块和行内两层，都是不可变的值。界面照它画；同一块的两份相等（`==`）时界面不重排它。
 *
 * 支持的范围照 docs/02-界面设计.md：段落、标题、粗体、斜体、删除线、行内代码、代码块、有序和无序列表（可以嵌套）、引用、
 * 链接（图片当成链接）、表格、分隔线。不做公式、HTML、脚注、引用式链接。
 */
sealed interface MdBlock {
    data class Paragraph(val inlines: List<Inline>) : MdBlock

    /** [level] 是 1～6。 */
    data class Heading(val level: Int, val inlines: List<Inline>) : MdBlock

    /** [closed] 是假的表示还没读到结尾的围栏（流式中途，或者回答本身没写完）。 */
    data class Code(val language: String?, val text: String, val closed: Boolean) : MdBlock

    /** [start] 是有序列表的起始编号；无序的是 null。 */
    data class ListBlock(val start: Int?, val items: List<ListItem>) : MdBlock

    data class Quote(val blocks: List<MdBlock>) : MdBlock

    data class Table(val header: List<List<Inline>>, val align: List<Align>, val rows: List<List<List<Inline>>>) : MdBlock

    data object Rule : MdBlock
}

/** 列表的一项：里面还是块（嵌套的列表、段落、代码块）。[task] 是 `- [ ]`、`- [x]` 的勾，不是任务项的是 null。 */
data class ListItem(val blocks: List<MdBlock>, val task: Boolean? = null)

enum class Align { NONE, LEFT, CENTER, RIGHT }

sealed interface Inline {
    data class Text(val text: String) : Inline
    data class Bold(val children: List<Inline>) : Inline
    data class Italic(val children: List<Inline>) : Inline
    data class Strike(val children: List<Inline>) : Inline
    data class Code(val text: String) : Inline

    /** 链接；图片也读成链接（[image] 为真），不显示图片。 */
    data class Link(val children: List<Inline>, val url: String, val image: Boolean = false) : Inline

    /** 硬换行（行尾两个空格、反斜杠）和段落里的软换行都读成它：手机屏幕窄，照原文换行更好读。 */
    data object Break : Inline
}

/** 一段行内元素的纯文字（复制、无障碍用）。 */
fun List<Inline>.plainText(): String = buildString { appendPlain(this@plainText) }

private fun StringBuilder.appendPlain(inlines: List<Inline>) {
    for (i in inlines) {
        when (i) {
            is Inline.Text -> append(i.text)
            is Inline.Code -> append(i.text)
            is Inline.Bold -> appendPlain(i.children)
            is Inline.Italic -> appendPlain(i.children)
            is Inline.Strike -> appendPlain(i.children)
            is Inline.Link -> appendPlain(i.children)
            Inline.Break -> append('\n')
        }
    }
}

/** 一段里的一块：一串行内的字，或者一张图（[ParagraphPiece.Image]，`![说明](地址)`）。 */
sealed interface ParagraphPiece {
    data class Inlines(val inlines: List<Inline>) : ParagraphPiece
    data class Image(val url: String, val alt: String) : ParagraphPiece
}

/** 这一段里有没有单独的图（不在别的链接、粗体里面的）。 */
fun List<Inline>.hasImage(): Boolean = any { it is Inline.Link && it.image }

/**
 * 一段拆成字和图（图单独占一块，界面上画在字的下面一行）。图前后的换行去掉；空的字不留。
 */
fun List<Inline>.splitImages(): List<ParagraphPiece> {
    val out = ArrayList<ParagraphPiece>()
    var run = ArrayList<Inline>()
    fun flush() {
        while (run.firstOrNull().let { it == Inline.Break || (it is Inline.Text && it.text.isBlank()) }) run.removeAt(0)
        while (run.lastOrNull().let { it == Inline.Break || (it is Inline.Text && it.text.isBlank()) }) run.removeAt(run.size - 1)
        if (run.isNotEmpty()) out += ParagraphPiece.Inlines(run)
        run = ArrayList()
    }
    for (i in this) {
        if (i is Inline.Link && i.image) {
            flush()
            out += ParagraphPiece.Image(i.url, i.children.plainText())
        } else {
            run += i
        }
    }
    flush()
    return out
}
