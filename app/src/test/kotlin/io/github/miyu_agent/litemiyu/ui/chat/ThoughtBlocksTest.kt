package io.github.miyu_agent.litemiyu.ui.chat

import io.github.miyu_agent.litemiyu.markdown.MarkdownStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

/** 正在想的那一步点开着时全文跟着长（[ThoughtBlocks]）：接着往后加的只解析新来的，前面的块是同一个对象；换了字从头来。 */
class ThoughtBlocksTest {
    private fun whole(text: String) = MarkdownStream().apply { append(text.trimStart()) }.blocks()

    @Test
    fun growingTextKeepsTheEarlierBlocks() {
        val p = ThoughtBlocks()
        val a = p.of("\n## 先看看 🤔\n\n第一段：读配置文件。\n\n")
        val b = p.of("\n## 先看看 🤔\n\n第一段：读配置文件。\n\n- 第二段：跑测试🧪")
        assertSame(a[0], b[0])
        assertEquals(whole("## 先看看 🤔\n\n第一段：读配置文件。\n\n- 第二段：跑测试🧪"), b)
    }

    @Test
    fun textThatIsNotAContinuationStartsOver() {
        val p = ThoughtBlocks()
        p.of("想一想 A 方案。")
        assertEquals(whole("换成 B：😀 更简单"), p.of("换成 B：😀 更简单"))
        // 同一段字再给一遍不重解析、结果一样
        assertEquals(whole("换成 B：😀 更简单"), p.of("换成 B：😀 更简单"))
    }
}
