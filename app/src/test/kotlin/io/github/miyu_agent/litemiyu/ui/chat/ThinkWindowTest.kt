package io.github.miyu_agent.litemiyu.ui.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 在想时的窗口从哪画起（[windowStart]）：开头隔一阵才挪、一次挪一大截、挪在行首、只往后挪；原来每来一行就去掉开头一行，
 * 位置不补，字一行一行跳上去。
 */
class ThinkWindowTest {
    private fun lines(n: Int) = (1..n).joinToString("\n") { "第 $it 行，想一想🙂" }

    @Test
    fun aShortThoughtStartsAtTheTop() {
        assertEquals(0, windowStart(lines(5), -1, 8))
    }

    @Test
    fun theFirstLookShowsTheLastTwoWindowsOfLines() {
        val t = lines(30)
        val s = windowStart(t, -1, 8)
        assertEquals(16, t.substring(s).count { it == '\n' } + 1)
        assertEquals('\n', t[s - 1])
    }

    @Test
    fun theStartOnlyMovesNowAndThenAndInBigSteps() {
        var t = lines(30)
        var s = windowStart(t, -1, 8)
        val moves = mutableListOf<Int>()
        for (n in 31..80) {
            t += "\n第 $n 行，想一想🙂"
            val next = windowStart(t, s, 8)
            assertTrue("只往后挪", next >= s)
            if (next != s) {
                moves += n
                assertEquals("挪在行首", '\n', t[next - 1])
                assertEquals("挪完剩 16 行", 16, t.substring(next).count { it == '\n' } + 1)
            }
            s = next
        }
        // 攒到 24 个换行（25 行）才挪、挪到剩 16 行：每来 9 行挪一次，不是每来一行挪一次
        assertEquals(listOf(39, 48, 57, 66, 75), moves)
    }

    @Test
    fun aHugeSingleLineKeepsItsTailWithoutSplittingAnEmoji() {
        val t = "🙂".repeat(2000)
        val s = windowStart(t, -1, 8)
        assertFalse(Character.isLowSurrogate(t[s]))
        assertTrue(t.length - s <= 1600)
    }
}
