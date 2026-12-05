package io.github.miyu_agent.litemiyu.ui.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 视口变高的那几帧只露、不推（[Reveal]，docs/02 第十一节第 19 条）。数取自帮手七十七在模拟器上逐帧量到的（logs/trace-hl-b1x5-1、
 * trace-sm-pre-1、trace-sm-b1-1 的 Q 行）。
 */
class RevealTest {
    @Test
    fun `键盘在收、这一帧视口还没变（dv 是 0）：还没滑上来的不照键盘的进度缩`() {
        // 改前：117 照 873/910 缩成 112，正文被提前推上来 5 像素，之后视口变高时再落回
        assertEquals(117f, Reveal.keyboardGlide(117f, left0 = 910, left = 873, dv = 0, closing = true))
    }

    @Test
    fun `键盘在收、最后一截视口不动、键盘停了：还没滑上来的不一下归零`() {
        assertEquals(40f, Reveal.keyboardGlide(40f, left0 = 60, left = 0, dv = 0, closing = true))
    }

    @Test
    fun `键盘在弹出：还没滑上来的照键盘的进度缩，和键盘同时停`() {
        assertEquals(50f, Reveal.keyboardGlide(100f, left0 = 400, left = 200, dv = -200, closing = false))
        assertEquals(0f, Reveal.keyboardGlide(100f, left0 = 40, left = 0, dv = -40, closing = false))
        // 剩下不到半个像素的当成 0
        assertEquals(0f, Reveal.keyboardGlide(1f, left0 = 400, left = 100, dv = -1, closing = false))
    }

    @Test
    fun `视口变高的那一帧（不论键盘往哪走）不缩、键盘没在动的不缩`() {
        assertEquals(80f, Reveal.keyboardGlide(80f, left0 = 400, left = 300, dv = 37, closing = false))
        assertEquals(80f, Reveal.keyboardGlide(80f, left0 = 0, left = 0, dv = 0, closing = false))
        assertEquals(0f, Reveal.keyboardGlide(0f, left0 = 400, left = 300, dv = 0, closing = false))
    }

    @Test
    fun `键盘在收时那一叠跟着长出来、垫的空白不够：吃不掉的藏到下沿外面，不往上推正文`() {
        // 发长话那一段：每帧先 dv=-4（运行状态行长了），再 dv=+37（键盘下去）；没有垫的空白，原来 4 像素每帧把正文往上推，累到 54
        assertEquals(4, Reveal.hide(shrink = 4, ate = 0, keyboardLeft = 873, closing = true))
        assertEquals(2, Reveal.hide(shrink = 12, ate = 10, keyboardLeft = 873, closing = true))
        assertEquals(0, Reveal.hide(shrink = 12, ate = 12, keyboardLeft = 873, closing = true))
    }

    @Test
    fun `键盘弹出、键盘没在动时出来的东西照第 18 条把正文顶上去，不藏`() {
        assertEquals(0, Reveal.hide(shrink = 120, ate = 0, keyboardLeft = 600, closing = false))
        assertEquals(0, Reveal.hide(shrink = 120, ate = 0, keyboardLeft = 0, closing = true))
    }

    @Test
    fun `视口在变高：dv 大于 0，或者键盘在收`() {
        assertTrue(Reveal.growing(dv = 37, keyboardLeft = 0, closing = false))
        assertTrue(Reveal.growing(dv = 0, keyboardLeft = 873, closing = true))
        assertTrue(Reveal.growing(dv = -4, keyboardLeft = 873, closing = true))
        assertFalse(Reveal.growing(dv = 0, keyboardLeft = 0, closing = true))
        assertFalse(Reveal.growing(dv = -40, keyboardLeft = 300, closing = false))
    }

    @Test
    fun `一轮在跑、那一叠收回去：顶上去的那一截落回，最老的那一行在视口里时不落过它`() {
        // 子代理状态行整块没了（168），最老的那一行要垫 172 才顶在最上面：一像素都不落，全垫（原来落 168、下面空出一截）
        assertEquals(0, Reveal.fall(room = 168, ate = 0, basePad = 172, padGoal = 0))
        // 只差 40 就顶到最上面：落 128、垫 40
        assertEquals(128, Reveal.fall(room = 168, ate = 0, basePad = 40, padGoal = 0))
        // 内容长过一屏（最老的那一行不在视口里）：照第 18 条，只垫回吃掉的
        assertEquals(68, Reveal.fall(room = 168, ate = 100, basePad = 0, padGoal = 0))
        assertEquals(0, Reveal.fall(room = 50, ate = 100, basePad = 0, padGoal = 0))
    }
}
