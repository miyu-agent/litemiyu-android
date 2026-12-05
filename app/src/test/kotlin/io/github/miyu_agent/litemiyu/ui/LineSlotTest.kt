package io.github.miyu_agent.litemiyu.ui

import org.junit.Assert.assertEquals
import org.junit.Test

/** 一行的格子（docs/02 第四节）：一段字的基线不管落在它自己的哪里，放进格子以后都落在格子的基线上。 */
class LineSlotTest {
    @Test
    fun everyPieceLandsOnTheSlotBaseline() {
        val slot = LineSlot(height = 57, baseline = 42)
        // 平常的字、带回退字体的字（λ⁴、表情、缅文：伸量更大，自己的基线更靠下）、等宽的小字
        for (own in listOf(42, 44, 46, 51, 38)) {
            assertEquals("own $own", 42, own + slot.offset(own))
        }
    }

    @Test
    fun aTallerBoxCentersTheSlot() {
        val slot = LineSlot(height = 57, baseline = 42)
        // 格子被外面撑到 67：字整体往下 5，基线在 47
        assertEquals(47, 44 + slot.offset(44, boxHeight = 67))
    }

    @Test
    fun sameNumbersAreTheSameSlot() {
        assertEquals(LineSlot(57, 42), LineSlot(57, 42))
        assertEquals(LineSlot(57, 42).hashCode(), LineSlot(57, 42).hashCode())
    }

    @Test
    fun theSlotIsTheTallerOfTheStyledLineAndTheReference() {
        // 写的行高比参照的字高：多出来的 12 像素照伸量的比例（基线 40/高 48）分，上面 10
        assertEquals(LineSlot(60, 50), LineSlot.of(natural = 48, naturalBaseline = 40, lineHeight = 60))
        // 写的行高比参照的字矮（小字配汉字）、没写行高：照参照的字自然的高
        assertEquals(LineSlot(52, 42), LineSlot.of(natural = 52, naturalBaseline = 42, lineHeight = 48))
        assertEquals(LineSlot(52, 42), LineSlot.of(natural = 52, naturalBaseline = 42, lineHeight = 0))
    }
}
