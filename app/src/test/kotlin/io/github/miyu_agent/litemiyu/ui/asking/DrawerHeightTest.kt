package io.github.miyu_agent.litemiyu.ui.asking

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 提问的抽屉的上限：键盘越高越低、收到 0 时正好是没有键盘时的，键盘收的最后几帧不先比终点高（帮手一百 askkb3 的那 77 像素）。 */
class DrawerHeightTest {
    private fun max(screen: Float, kb: Float) = DrawerHeight.max(screen, kb, 0.5f, 0.6f)

    @Test
    fun withoutKeyboardHalfTheScreen() {
        assertEquals(370f, max(740f, 0f), 0.001f)
    }

    @Test
    fun aRealKeyboardLeavesSixTenthsOfTheRest() {
        // 键盘 300dp：剩下 440 的六成，同原来
        assertEquals(264f, max(740f, 300f), 0.001f)
    }

    @Test
    fun aLowKeyboardNeverMakesItTallerThanWithout() {
        // 日志里那一帧：键盘还剩约 80dp 时原来是 (740 - 80) × 0.6 = 396，比没有键盘时的 370 高 26dp（77 像素）
        assertEquals(370f, max(740f, 80f), 0.001f)
        assertEquals(370f, max(740f, 1f), 0.001f)
    }

    @Test
    fun keyboardGoingDownOnlyEverGrowsIt() {
        var last = 0f
        for (kb in 400 downTo 0) {
            val h = max(740f, kb.toFloat())
            assertTrue("键盘 $kb 时 $h 比上一帧的 $last 矮", h >= last)
            last = h
        }
        assertEquals(370f, last, 0.001f)
    }
}
