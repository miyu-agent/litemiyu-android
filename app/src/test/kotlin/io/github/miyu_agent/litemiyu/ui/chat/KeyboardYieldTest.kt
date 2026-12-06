package io.github.miyu_agent.litemiyu.ui.chat

import org.junit.Assert.assertEquals
import org.junit.Test

class KeyboardYieldTest {
    @Test
    fun theBarShrinksWithTheKeyboard() {
        // 横屏：顶栏 168 像素，键盘整高 607：没出来时整高，出来一半剩一半，到顶收没
        assertEquals(168, YieldMath.height(168, 0f, 607f))
        assertEquals(84, YieldMath.height(168, 303.5f, 607f))
        assertEquals(0, YieldMath.height(168, 607f, 607f))
    }

    @Test
    fun anUnknownHeightKeepsTheWholeBar() {
        // 平板上浮着的键盘不报高度、刚开始还没报：顶栏照旧整高，不一帧收没
        assertEquals(168, YieldMath.height(168, 0f, 0f))
        assertEquals(168, YieldMath.height(168, 40f, 0f))
    }

    @Test
    fun aKeyboardTallerThanTheGuessStillEndsAtZero() {
        assertEquals(0, YieldMath.height(168, 700f, 607f))
    }
}
