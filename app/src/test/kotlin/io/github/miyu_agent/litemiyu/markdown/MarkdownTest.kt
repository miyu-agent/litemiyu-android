package io.github.miyu_agent.litemiyu.markdown

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkdownTest {
    private fun parse(s: String) = BlockParser.parse(s)
    private fun t(s: String) = Inline.Text(s)

    @Test
    fun headingsAndParagraphs() {
        val b = parse("# 标题一 #\n\n正文 **粗** 和 *斜* 和 `code` 和 ~~删~~。\n第二行\n\nSetext\n===")
        assertEquals(MdBlock.Heading(1, listOf(t("标题一"))), b[0])
        assertEquals(
            MdBlock.Paragraph(
                listOf(
                    t("正文 "), Inline.Bold(listOf(t("粗"))), t(" 和 "), Inline.Italic(listOf(t("斜"))), t(" 和 "),
                    Inline.Code("code"), t(" 和 "), Inline.Strike(listOf(t("删"))), t("。"), Inline.Break, t("第二行"),
                ),
            ),
            b[1],
        )
        assertEquals(MdBlock.Heading(1, listOf(t("Setext"))), b[2])
        assertEquals(3, b.size)
    }

    @Test
    fun hashWithoutSpaceIsNotAHeading() {
        assertEquals(listOf(MdBlock.Paragraph(listOf(t("#tag")))), parse("#tag"))
    }

    @Test
    fun codeBlocks() {
        val b = parse("```kotlin\nval a = 1\n\n  val b = 2\n```\n后面")
        assertEquals(MdBlock.Code("kotlin", "val a = 1\n\n  val b = 2", true), b[0])
        assertEquals(MdBlock.Paragraph(listOf(t("后面"))), b[1])
        // 没写完的代码块：一直到结尾都是代码。
        assertEquals(listOf(MdBlock.Code(null, "a\n# 不是标题", false)), parse("~~~\na\n# 不是标题"))
        // 空的代码块
        assertEquals(listOf(MdBlock.Code("sh", "", true)), parse("```sh\n```"))
    }

    @Test
    fun listsAndNesting() {
        val b = parse("- 一\n- 二\n  - 嵌套 `x`\n  - 嵌套二\n- 三\n\n3. 三\n4. 四\n\n- [x] 做完了\n- [ ] 没做")
        val l = b[0] as MdBlock.ListBlock
        assertNull(l.start)
        assertEquals(3, l.items.size)
        val nested = l.items[1].blocks[1] as MdBlock.ListBlock
        assertEquals(2, nested.items.size)
        assertEquals(MdBlock.Paragraph(listOf(t("嵌套 "), Inline.Code("x"))), nested.items[0].blocks[0])
        val o = b[1] as MdBlock.ListBlock
        assertEquals(3, o.start)
        assertEquals(2, o.items.size)
        val tasks = b[2] as MdBlock.ListBlock
        assertEquals(true, tasks.items[0].task)
        assertEquals(false, tasks.items[1].task)
        assertEquals(MdBlock.Paragraph(listOf(t("没做"))), tasks.items[1].blocks[0])
    }

    @Test
    fun looseListWithParagraphsAndCode() {
        val b = parse("1. 第一\n\n   接着第一\n\n   ```\n   code\n   ```\n2. 第二\n\n不在列表里")
        val l = b[0] as MdBlock.ListBlock
        assertEquals(2, l.items.size)
        assertEquals(3, l.items[0].blocks.size)
        assertEquals(MdBlock.Code(null, "code", true), l.items[0].blocks[2])
        assertEquals(MdBlock.Paragraph(listOf(t("不在列表里"))), b[1])
    }

    @Test
    fun quotesAndRules() {
        val b = parse("> 引用 **一**\n> > 再嵌套\n懒惰的续行\n\n---\n***")
        val q = b[0] as MdBlock.Quote
        assertEquals(MdBlock.Paragraph(listOf(t("引用 "), Inline.Bold(listOf(t("一"))))), q.blocks[0])
        val inner = q.blocks[1] as MdBlock.Quote
        assertEquals(MdBlock.Paragraph(listOf(t("再嵌套"), Inline.Break, t("懒惰的续行"))), inner.blocks[0])
        assertEquals(MdBlock.Rule, b[1])
        assertEquals(MdBlock.Rule, b[2])
    }

    @Test
    fun tables() {
        val b = parse("前面一段\n| 名字 | 说明 | 数 |\n|:---|:-:|--:|\n| a | `x|y` | 1 |\n| b \\| c |\n\n后面")
        assertEquals(MdBlock.Paragraph(listOf(t("前面一段"))), b[0])
        val table = b[1] as MdBlock.Table
        assertEquals(listOf(Align.LEFT, Align.CENTER, Align.RIGHT), table.align)
        assertEquals(listOf(listOf(t("名字")), listOf(t("说明")), listOf(t("数"))), table.header)
        assertEquals(listOf(Inline.Code("x|y")), table.rows[0][1])
        // 少了的格补空，多余的丢掉；转义的竖线是字。
        assertEquals(listOf(t("b | c")), table.rows[1][0])
        assertEquals(emptyList<Inline>(), table.rows[1][2])
        assertEquals(MdBlock.Paragraph(listOf(t("后面"))), b[2])
    }

    @Test
    fun linksAndUrls() {
        val p = (parse("看 [文档](https://a.b/c_(d) \"标题\") 和 ![图](x.png) 还有 https://e.f/g。和 <http://h.i>")[0]
            as MdBlock.Paragraph).inlines
        assertEquals(Inline.Link(listOf(t("文档")), "https://a.b/c_(d)"), p[1])
        assertEquals(Inline.Link(listOf(t("图")), "x.png", image = true), p[3])
        assertEquals(Inline.Link(listOf(t("https://e.f/g")), "https://e.f/g"), p[5])
        assertEquals(Inline.Link(listOf(t("http://h.i")), "http://h.i"), p[7])
    }

    @Test
    fun emphasisEdgeCases() {
        fun inl(s: String) = InlineParser.parse(s)
        assertEquals(listOf(t("snake_case_name")), inl("snake_case_name"))
        assertEquals(listOf(t("2 * 3 * 4")), inl("2 * 3 * 4"))
        assertEquals(listOf(Inline.Bold(listOf(Inline.Italic(listOf(t("都有")))))), inl("***都有***"))
        assertEquals(listOf(Inline.Italic(listOf(t("a "), Inline.Bold(listOf(t("b"))), t(" c")))), inl("*a **b** c*"))
        assertEquals(listOf(t("**没关上")), inl("**没关上"))
        assertEquals(listOf(t("`没关上")), inl("`没关上"))
        assertEquals(listOf(t("*转义*")), inl("\\*转义\\*"))
        assertEquals(listOf(Inline.Code("a `b` c")), inl("`` a `b` c ``"))
        assertEquals(listOf(Inline.Bold(listOf(t("中文🙂表情😀")))), inl("**中文🙂表情😀**"))
        // 主线 MD-2（CommonMark CJK-friendly）：中文紧挨全角标点的加粗照样画（docs/01 末尾「变基以后的变化」第 8 条）
        assertEquals(listOf(Inline.Bold(listOf(t("遥测（telemetry）"))), t("是指📡")), inl("**遥测（telemetry）**是指📡"))
        assertEquals(listOf(t("见"), Inline.Bold(listOf(t("「设置」"))), t("。")), inl("见**「设置」**。"))
    }

    @Test
    fun streamingEqualsFullParseAtEveryPrefix() {
        val sample = SAMPLE
        val stream = MarkdownStream()
        for (i in sample.indices) {
            stream.append(sample.substring(i, i + 1))
            val full = BlockParser.parse(sample.substring(0, i + 1))
            assertEquals("prefix of ${i + 1} chars", full, stream.blocks())
        }
    }

    @Test
    fun streamingInRandomPiecesAndKeepsSettledInstances() {
        val stream = MarkdownStream()
        val rnd = java.util.Random(7)
        var at = 0
        var previous: List<MdBlock> = emptyList()
        while (at < SAMPLE.length) {
            val n = 1 + rnd.nextInt(40)
            val end = minOf(SAMPLE.length, at + n)
            stream.append(SAMPLE.substring(at, end))
            at = end
            val now = stream.blocks()
            assertEquals(BlockParser.parse(SAMPLE.substring(0, at)), now)
            // 除了上一次的最后一块，上一次的块都原样（同一个实例）留着。
            for (k in 0 until previous.size - 1) assertSame(previous[k], now[k])
            previous = now
        }
        assertEquals(12, previous.size)
        assertSame(previous, stream.blocks())
    }

    @Test
    fun veryLongLinesAndWeirdInputDoNotHangOrCrash() {
        val inputs = listOf(
            "很长的一行🙂".repeat(40_000),
            "*".repeat(50_000),
            "[".repeat(50_000) + "x",
            "*a ".repeat(20_000),
            "`".repeat(10_001) + "a" + "``".repeat(3_000),
            "> ".repeat(5_000) + "深",
            (0 until 2_000).joinToString("\n") { "  ".repeat(it) + "- 深" },
            "|".repeat(10_000) + "\n" + "|-".repeat(5_000),
            "\u0000￿\uD83D\r\n\t```\r\n",
            "![".repeat(20_000),
            "<https://".repeat(10_000),
            "_".repeat(30_000) + "a" + "_".repeat(30_000),
        )
        for (s in inputs) {
            val start = System.nanoTime()
            val blocks = BlockParser.parse(s)
            val ms = (System.nanoTime() - start) / 1_000_000
            assertTrue("took $ms ms for input of ${s.length}", ms < 5_000)
            assertTrue(blocks.isNotEmpty())
        }
    }

    companion object {
        /** 流式测试用的一篇：每种块都有，有中文、英文和表情。 */
        val SAMPLE = """
            |# 长回答 📝
            |
            |This mixes **中文** and *English* 🙂, with `code` and [a link](https://example.com).
            |第二行接着写
            |
            |## 列表
            |
            |- 第一项
            |- 第二项 **粗**
            |  - 嵌套 `x`
            |  - 嵌套二 😀
            |- 第三项
            |
            |1. 一
            |2. 二
            |
            |```kotlin
            |fun main() {
            |    println("你好")
            |}
            |```
            |
            || 名字 | 说明 |
            ||---|---:|
            || a | 第一个 🙂 |
            || b | second |
            |
            |> 引用一句
            |> 第二行
            |
            |---
            |
            |Setext 标题
            |---
            |
            |最后一段，带一个没关上的 **粗
            |```
            |没写完的代码
        """.trimMargin()
    }
}
