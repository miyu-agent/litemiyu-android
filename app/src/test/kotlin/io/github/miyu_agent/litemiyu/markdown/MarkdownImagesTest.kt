package io.github.miyu_agent.litemiyu.markdown

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 带图的一段拆成字和图：图单独一块，图前后的换行去掉，图在链接、粗体里面的不拆。 */
class MarkdownImagesTest {
    private fun para(s: String) = (BlockParser.parse(s).single() as MdBlock.Paragraph).inlines

    @Test
    fun imagesAreSplitOutOfTheParagraph() {
        val inlines = para("看这张图🙂：\n![折线图 📈](out/图表.png)\n还有网上的 ![logo](https://example.com/a.png) 完。")
        assertTrue(inlines.hasImage())
        val pieces = inlines.splitImages()
        assertEquals(5, pieces.size)
        assertEquals("看这张图🙂：", (pieces[0] as ParagraphPiece.Inlines).inlines.plainText())
        assertEquals(ParagraphPiece.Image("out/图表.png", "折线图 📈"), pieces[1])
        assertEquals("还有网上的 ", (pieces[2] as ParagraphPiece.Inlines).inlines.plainText())
        assertEquals(ParagraphPiece.Image("https://example.com/a.png", "logo"), pieces[3])
        assertEquals(" 完。", (pieces[4] as ParagraphPiece.Inlines).inlines.plainText())
    }

    @Test
    fun aParagraphThatIsOnlyAnImage() {
        val pieces = para("![](/storage/emulated/0/Pictures/截图.png)").splitImages()
        assertEquals(1, pieces.size)
        assertEquals("/storage/emulated/0/Pictures/截图.png", (pieces[0] as ParagraphPiece.Image).url)
    }

    @Test
    fun plainLinksAndNestedImagesAreNotSplit() {
        assertFalse(para("一个 [链接](https://example.com) 而已").hasImage())
        assertFalse(para("**粗的 ![图](a.png)**").hasImage())
    }
}
