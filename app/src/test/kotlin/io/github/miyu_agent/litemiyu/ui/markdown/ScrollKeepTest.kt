package io.github.miyu_agent.litemiyu.ui.markdown

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertSame
import org.junit.Test

/** 代码块、表格滚到哪儿记在回答那一项上（[ScrollKeep]）：块被重新建时用同一个名字取回同一份。 */
class ScrollKeepTest {
    @Test
    fun theSameNameGetsTheSameScrollBack() {
        val keep = ScrollKeep()
        assertSame(keep.horizontal("mono:fun main() {"), keep.horizontal("mono:fun main() {"))
        assertNotEquals(keep.horizontal("a"), keep.horizontal("b"))
        // 另一项（另一份 ScrollKeep）不共用
        assertNotEquals(keep.horizontal("a"), ScrollKeep().horizontal("a"))
    }

    @Test
    fun theNameIsTheFirstLineSoItDoesNotChangeWhileTheBlockGrows() {
        val head = "fun main() { println(\"你好🙂\") }"
        assertEquals(keepKey("code", "$head\nline 2"), keepKey("code", "$head\nline 2\nline 3\n"))
        assertEquals("code:$head", keepKey("code", head))
        assertNotEquals(keepKey("code", head), keepKey("mono", head))
    }

    @Test
    fun aLongFirstLineIsCutWithoutSplittingAnEmoji() {
        // 第 80 个字符正好落在一个表情（两个 char）中间：往前退一个，不留半个表情
        val text = "a".repeat(79) + "🙂" + "tail"
        val key = keepKey("mono", text)
        assertEquals("mono:" + "a".repeat(79), key)
        assertEquals("mono:" + "字".repeat(80), keepKey("mono", "字".repeat(200)))
    }
}
