package io.github.miyu_agent.litemiyu.ui.markdown

import androidx.compose.ui.unit.TextUnitType
import io.github.miyu_agent.litemiyu.markdown.MdBlock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 守着第一版真机上的缺陷：标题的字号写成了 em，在 Android 上乘的是画笔默认的 12 像素，比正文小得多；和正文排版的几条规矩
 * （docs/02 第四节「正文的排版」）。每一套（[MdType]）都要守。
 */
class MdStylesTest {
    private val all = listOf(MdType.Before, MdType.A, MdType.B, MdType.C)

    @Test
    fun headingSizesAreSpAndNotSmallerThanTheBody() {
        for (t in all) {
            for (level in 1..6) {
                val size = headingStyle(level, t).fontSize
                assertEquals("${t.name} level $level", TextUnitType.Sp, size.type)
                assertTrue("${t.name} level $level: $size < ${t.bodySp}", size.value >= t.bodySp)
                assertEquals("${t.name} level $level", TextUnitType.Sp, headingStyle(level, t).lineHeight.type)
            }
        }
    }

    @Test
    fun theFirstThreeLevelsAreLargerThanTheBodyAndShrinkInOrder() {
        for (t in all) {
            val sizes = (1..4).map { headingStyle(it, t).fontSize.value }
            assertEquals(t.bodySp, sizes[3], 0.01f)
            assertTrue(t.name, sizes[0] > sizes[1] && sizes[1] > sizes[2] && sizes[2] > t.bodySp)
        }
        // 第七节第 2 条（项目主人定的）：一级 1.5 倍、二级 1.3 倍、三级 1.15 倍；默认的乙和丙照它
        for (t in listOf(MdType.B, MdType.C)) {
            val sizes = (1..3).map { headingStyle(it, t).fontSize.value }
            assertEquals(t.bodySp * 1.5f, sizes[0], 0.01f)
            assertEquals(t.bodySp * 1.3f, sizes[1], 0.01f)
            assertEquals(t.bodySp * 1.15f, sizes[2], 0.01f)
        }
    }

    @Test
    fun headingsHaveMoreRoomAboveThanBelow() {
        for (t in all) {
            for (level in 1..6) {
                val (top, bottom) = blockSpacing(MdBlock.Heading(level, emptyList()), t)
                assertTrue("${t.name} level $level", top > bottom)
            }
        }
    }

    @Test
    fun theNewSetsLeaveRoomForEveryScript() {
        // 行高容得下汉字的满格、拉丁字母带上下符号：不小于 1.6 倍
        for (t in listOf(MdType.A, MdType.B, MdType.C)) {
            assertTrue(t.name, t.bodyLine >= 1.6f)
            assertTrue(t.name, t.codeLine >= 1.45f && t.tableLineHeight >= 1.4f)
        }
        // 段距不小于半个行高（甲照 miyu-web 的 0.8em，比 1.72 倍行高的一半 0.86em 小一点，不在这一条里）
        for (t in listOf(MdType.B, MdType.C)) assertTrue(t.name, t.gap >= t.bodySp * t.bodyLine / 2)
    }

    @Test
    fun twoBlocksAreOneGapApartAndHeadingsTakeTheirOwnRoom() {
        val t = MdType.B
        val para = MdBlock.Paragraph(emptyList())
        val (_, paraBottom) = blockSpacing(para, t)
        val (paraTop, _) = blockSpacing(para, t)
        assertEquals(t.gap, (paraBottom + paraTop).value, 0.01f)
        val (headTop, headBottom) = blockSpacing(MdBlock.Heading(2, emptyList()), t)
        assertEquals(t.head(2).top, (paraBottom + headTop).value, 0.01f)
        assertEquals(t.head(2).bottom, (headBottom + paraTop).value, 0.01f)
    }

    @Test
    fun theDefaultIsB() {
        assertSame(MdType.B, MdType.pick('?'))
        assertSame(MdType.A, MdType.pick('A'))
        assertSame(MdType.C, MdType.pick('C'))
        assertSame(MdType.Before, MdType.pick('0'))
    }
}
