package io.github.miyu_agent.litemiyu.ui.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.roundToInt

/**
 * 一轮下面那一行（照终端 `lm2-ui/src/ui/done_row.rs` 的 `pieces` 和它的测试）：不省略、不缩写任何一段，放不下时只在「 · 」处折行，
 * 折下来的那一行以「· 」打头；一段比一整行还宽时才从末尾截掉加 `…`，开头永远不出现省略号。
 *
 * 两种量字宽：[cols] 照终端按列数（和终端的测试逐条对照）；[fake] 照手机上的像素：12sp 的字在密度 3 的屏幕上，拉丁字母、数字
 * 约 0.5em（18 px），中文 1em（36 px），表情和省略号按 1em 算，再乘字体缩放。真机 1080 宽时这一行的字可用 [PHONE] px
 * （左边距 16dp、图标 13dp 加 6dp、右边距 4dp、复制按钮 44dp）。
 */
class TurnFooterTest {
    @Test
    fun aNarrowDoneLineBreaksOnlyBetweenSegments() {
        // 终端 a_narrow_done_line_breaks_only_between_segments（2026-09-29 28 列实测：照字折把模型名从中间劈开）。
        val parts = listOf("▣ 20:39", "dev/deepseek-v4.1-flash", "2.8s", "3.8k(C83%)")
        assertEquals(listOf("▣ 20:39", "· dev/deepseek-v4.1-flash", "· 2.8s · 3.8k(C83%)"), doneLines(parts, 25, cols))
        assertEquals("放得下：一行", listOf(parts.joinToString(SEP)), doneLines(parts, 80, cols))
        // 一格比一行还宽：截掉加 …（只在末尾）。
        val narrow = doneLines(parts, 12, cols)
        assertTrue(narrow.toString(), narrow.all { cols(it) <= 12 })
        assertTrue(narrow.toString(), narrow.any { it.endsWith(ELLIPSIS) })
        assertTrue(narrow.toString(), narrow.none { it.startsWith(ELLIPSIS) })
    }

    @Test
    fun theRealModelIsWrittenInFullAtBothFontScales() {
        // 真模型的编号很长：照核心给的写全，放不下时整段挪到下一行，不缩、不省略。
        for (scale in listOf(1.0, 1.3)) {
            val m = fake(scale)
            val lines = doneLines(REAL, PHONE, m)
            val where = "字体 $scale：$lines"
            assertTrue(where, lines.all { m(it) <= PHONE })
            assertTrue(where, lines.none { ELLIPSIS in it })
            assertTrue(where, lines.drop(1).all { it.startsWith(WRAP_LEAD) })
            assertTrue(where, lines.any { MODEL in it })
            // 接回去和原来一样（折行只是把「 · 」换成换行加「· 」）
            assertEquals(where, REAL.joinToString(SEP), lines.joinToString(" "))
        }
        assertEquals(listOf("13:20", "· $MODEL", "· 7m 42s · 66.2k(C95%) · 127 tok/s"), doneLines(REAL, PHONE, fake(1.3)))
    }

    @Test
    fun chineseAndEmojiSegmentsAreNeverSplitInsideACharacter() {
        val parts = listOf("下午 1:20", "通义千问/通义千问-长上下文增强版-二〇二六年冬季🙂", "7分42秒", "6.6万(缓存95%)")
        val m = fake(1.0)
        for (room in listOf(200, 400, 828, 2000)) {
            val lines = doneLines(parts, room, m)
            val where = "$room：$lines"
            assertTrue(where, lines.all { m(it) <= room })
            assertTrue(where, lines.none { it.startsWith(ELLIPSIS) })
            // 没有被劈开的代理对（表情是两个 char）
            assertTrue(where, lines.all { l -> l.indices.none { Character.isHighSurrogate(l[it]) && (it + 1 >= l.length || !Character.isLowSurrogate(l[it + 1])) } })
        }
        // 比一行还宽的那一段截在末尾，留着开头
        val cut = doneLines(parts, 400, m)
        assertTrue(cut.toString(), cut.any { it.startsWith("· 通义千问/") && it.endsWith(ELLIPSIS) })
    }

    @Test
    fun clipEndKeepsTheHeadAndWholeCharacters() {
        assertEquals("deepseek-v4.1-flash", clipEnd("deepseek-v4.1-flash", 19, cols))
        assertEquals("deepseek-v…", clipEnd("deepseek-v4.1-flash", 11, cols))
        assertEquals("模型…", clipEnd("模型二🙂", 5, cols))
        assertEquals("…", clipEnd("模型二🙂", 1, cols))
    }

    @Test
    fun emptyAndSingleSegments() {
        assertEquals(listOf("已中断"), doneLines(listOf("已中断"), PHONE, fake(1.0)))
        assertEquals(emptyList<String>(), doneLines(emptyList(), PHONE, fake(1.0)))
        assertFalse(doneLines(listOf("13:20", "7m 42s"), 10, cols).any { it.isEmpty() })
    }

    companion object {
        const val MODEL = "opencode-go/deepseek-v4.1-flash"
        val REAL = listOf("13:20", MODEL, "7m 42s", "66.2k(C95%)", "127 tok/s")
        const val PHONE = 831

        /** 假的量字宽：拉丁 18 px、中文和表情和省略号 36 px，乘字体缩放。 */
        fun fake(scale: Double): (String) -> Int = { s ->
            var w = 0.0
            var i = 0
            while (i < s.length) {
                val cp = s.codePointAt(i)
                w += if (cp < 0x2000) 18.0 else 36.0
                i += Character.charCount(cp)
            }
            (w * scale).roundToInt()
        }

        /** 照终端按列数量（unicode-width 的做法：中日韩的字、全角、表情两列，别的一列，`…`、`▣` 一列）。 */
        val cols: (String) -> Int = { s ->
            var w = 0
            var i = 0
            while (i < s.length) {
                val cp = s.codePointAt(i)
                w += if (cp in 0x2E80..0x9FFF || cp in 0xF900..0xFAFF || cp in 0xFF00..0xFF60 || cp >= 0x1F300) 2 else 1
                i += Character.charCount(cp)
            }
            w
        }
    }
}
