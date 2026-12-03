package io.github.miyu_agent.litemiyu.ui.markdown

import androidx.compose.ui.unit.TextUnitType
import io.github.miyu_agent.litemiyu.markdown.MdBlock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 守着第一版真机上的缺陷：标题的字号写成了 em，在 Android 上乘的是画笔默认的 12 像素，比正文小得多。 */
class MdStylesTest {
    private val body = BodyStyle.fontSize

    @Test
    fun headingSizesAreSpAndNotSmallerThanTheBody() {
        assertEquals(TextUnitType.Sp, body.type)
        for (level in 1..6) {
            val size = headingStyle(level).fontSize
            assertEquals("level $level", TextUnitType.Sp, size.type)
            assertTrue("level $level: $size < $body", size.value >= body.value)
            assertEquals("level $level", TextUnitType.Sp, headingStyle(level).lineHeight.type)
        }
    }

    @Test
    fun theFirstThreeLevelsAreLargerThanTheBodyAndShrinkInOrder() {
        val sizes = (1..4).map { headingStyle(it).fontSize.value }
        assertEquals(body.value * 1.5f, sizes[0], 0.01f)
        assertEquals(body.value * 1.3f, sizes[1], 0.01f)
        assertEquals(body.value * 1.15f, sizes[2], 0.01f)
        assertEquals(body.value, sizes[3], 0.01f)
        assertTrue(sizes[0] > sizes[1] && sizes[1] > sizes[2] && sizes[2] > body.value)
    }

    @Test
    fun headingsHaveMoreRoomAboveThanBelow() {
        for (level in 1..6) {
            val (top, bottom) = blockSpacing(MdBlock.Heading(level, emptyList()))
            assertTrue("level $level", top > bottom)
        }
    }
}
