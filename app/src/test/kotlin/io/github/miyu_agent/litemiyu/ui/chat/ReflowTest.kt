package io.github.miyu_agent.litemiyu.ui.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 转屏、改字体、换语言以后最上面那一条放回原处（[Reflow]，docs/02 第十一节第 21 条、第二十七节）。 */
class ReflowTest {
    @Test
    fun `第一次排版不算变了`() {
        val r = Reflow()
        r.config = listOf(360, 1.0f, "en-US")
        assertFalse(r.changed(1080))
        assertFalse(r.changed(1080))
    }

    @Test
    fun `宽变了算一次，之后同样的宽不再算`() {
        val r = Reflow()
        assertFalse(r.changed(1080))
        // 竖屏 → 横屏（内容限宽 720dp）
        assertTrue(r.changed(2160))
        assertFalse(r.changed(2160))
        assertTrue(r.changed(1080))
    }

    @Test
    fun `宽没变、字体或者语言变了也算`() {
        val r = Reflow()
        r.config = listOf(360, 1.0f, "en-US")
        assertFalse(r.changed(1080))
        r.config = listOf(360, 1.3f, "en-US")
        assertTrue(r.changed(1080))
        assertFalse(r.changed(1080))
        r.config = listOf(360, 1.3f, "zh-CN")
        assertTrue(r.changed(1080))
        // 配置一样的新对象不算
        r.config = listOf(360, 1.3f, "zh-CN")
        assertFalse(r.changed(1080))
    }

    @Test
    fun `整个在视口里的照原来的像素放`() {
        assertEquals(120f, Reflow.keepAt(120f, oldSize = 300, newSize = 900), 0.01f)
        assertEquals(0f, Reflow.keepAt(0f, oldSize = 300, newSize = 100), 0.01f)
    }

    @Test
    fun `有一截在视口上面的照露出来的比例放`() {
        // 竖屏时一段 2000 像素的回答上面 1500 在视口外；横屏以后它只有 1000 高：照像素放会整个跑出视口，照比例是 -750
        assertEquals(-750f, Reflow.keepAt(-1500f, oldSize = 2000, newSize = 1000), 0.01f)
        // 变高（横 → 竖）同理
        assertEquals(-1500f, Reflow.keepAt(-750f, oldSize = 1000, newSize = 2000), 0.01f)
    }

    @Test
    fun `它这一帧没排出来、或者原来的高不知道：照原来的像素`() {
        assertEquals(-300f, Reflow.keepAt(-300f, oldSize = 600, newSize = null), 0.01f)
        assertEquals(-300f, Reflow.keepAt(-300f, oldSize = 0, newSize = 500), 0.01f)
    }

    @Test
    fun `整体挪了一样多的是滚：交回挪了多少；各挪各的、没有可比的不算`() {
        // 帮手一百 rotup 第 2 遍：甩的最后几帧没排版，每一行都往下 73（t1.0.66 1459 → 1386）
        assertEquals(-73f, Reflow.shift(listOf(-73f, -73f, -73f, -73f))!!, 0f)
        assertEquals(null, Reflow.shift(listOf(-73f, -73f, 120f)))
        assertEquals(null, Reflow.shift(emptyList()))
        assertEquals(0f, Reflow.shift(listOf(0f, 0.4f))!!, 0f)
    }
}
