package io.github.miyu_agent.litemiyu.ui.chat

import io.github.miyu_agent.litemiyu.ui.chat.TurnFooterTest.Companion.FULL
import io.github.miyu_agent.litemiyu.ui.chat.TurnFooterTest.Companion.MAGPIE
import io.github.miyu_agent.litemiyu.ui.chat.TurnFooterTest.Companion.PHONE
import io.github.miyu_agent.litemiyu.ui.chat.TurnFooterTest.Companion.REAL
import io.github.miyu_agent.litemiyu.ui.chat.TurnFooterTest.Companion.fake
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.roundToInt

/**
 * 收尾行的字和右边的按钮不叠（h62，项目主人：「正文输出最后，那两个按钮和最后的信息行重叠了」）：按钮的宽是量出来的（几个、各多宽是参数），
 * 按钮的触摸范围（44dp 见方）竖着盖住最后几行（[besideRows]），这几行都给它留地方（[footerRows] 的 beside）。
 * 量字宽照 [TurnFooterTest.fake]（密度 3 的屏幕，12sp 的字，乘字体缩放）；一行高 16sp × 缩放 × 3。
 */
class FooterBesideTest {
    private fun btn(n: Int) = if (n == 0) 0 else n * TOUCH + GAP
    private fun line(scale: Double) = (16 * 3 * scale).roundToInt()

    @Test
    fun theButtonsCoverTheLineAboveTheLastWhenTheyAreTallerThanALine() {
        assertEquals(0, besideRows(48, 0))
        assertEquals(1, besideRows(48, 48))
        assertEquals(1, besideRows(48, 30))
        // 44dp 的触摸范围对 16sp 的行：字体 1.0、1.15、1.3 都盖到上一行，不到再上一行
        for (s in SCALES) assertEquals("缩放 $s", 2, besideRows(line(s), TOUCH))
        // 很矮的行（假想）：盖住三行
        assertEquals(3, besideRows(30, TOUCH))
    }

    @Test
    fun theLineAboveTheLastNoLongerRunsUnderTheButtons() {
        // 原来（只给最后一行留）：第一行写满到整行宽、伸到两个按钮底下
        val old = footerRows(MAGPIE, 1, PHONE, btn(2), fake(1.15))
        assertTrue(fake(1.15)(old.lines[0]) > PHONE - btn(2))
        val now = footerRows(MAGPIE, 1, PHONE, btn(2), fake(1.15), beside = besideRows(line(1.15), TOUCH))
        assertFits(now.lines, PHONE, btn(2), 2, fake(1.15))
        assertKeepsCells(MAGPIE, now)
    }

    @Test
    fun oneButtonTwoButtonsNoButton() {
        val m = fake(1.3)
        for (n in 0..2) {
            val beside = besideRows(line(1.3), if (n == 0) 0 else TOUCH)
            val r = footerRows(REAL, 1, PHONE, btn(n), m, beside)
            assertFits(r.lines, PHONE, btn(n), beside, m)
            assertKeepsCells(REAL, r)
        }
        // 没有按钮：每一行都用整行的宽度，和原来一样
        assertEquals(footerRows(MAGPIE, 1, PHONE, 0, m).lines, footerRows(MAGPIE, 1, PHONE, 0, m, beside = 0).lines)
    }

    @Test
    fun aLineThatMissesByOnePixelMovesItsLastCellDown() {
        val m = fake(1.0)
        val parts = listOf("21:13", "m1", "40.1s", "1.2k(C0%)", "1 tok/s")
        val full = m(parts.joinToString(SEP))
        val room = full + 500
        // 整行放得下、连按钮差一个像素：最后一格折下去，按钮跟着它
        val r = footerRows(parts, 1, room, room - full + 1, m, beside = 2)
        assertEquals(listOf("21:13 · m1 · 40.1s · 1.2k(C0%)", "· 1 tok/s"), r.lines)
        assertFits(r.lines, room, room - full + 1, 2, m)
        // 正好放得下的不挪
        assertEquals(listOf(parts.joinToString(SEP)), footerRows(parts, 1, room, room - full, m, beside = 2).lines)
    }

    @Test
    fun everyFontEveryLanguageEveryButtonCount() {
        val zh = listOf("21:13", FULL, "用时 40.1 秒", "1.2k（缓存命中 0%）", "每秒 1 个词元 🚀")
        val longest = listOf("23:59", "very-long-provider-name/opencode-go/deepseek-v4.1-flash-thinking-preview-0925", "1h 07m 42s", "1.2M(C95%)", "1234 tok/s")
        for (parts in listOf(MAGPIE, REAL, zh, longest)) for (s in SCALES) for (n in 0..2) for (room in listOf(PHONE, 720, 600)) {
            val m = fake(s)
            val beside = besideRows(line(s), if (n == 0) 0 else TOUCH)
            val r = footerRows(parts, 1, room, btn(n), m, beside)
            assertFits(r.lines, room, btn(n), beside, m)
            assertTrue("$parts $s $n $room", r.lines.none { it.startsWith(ELLIPSIS) })
        }
    }

    /** 最后 [beside] 行连按钮放得下、别的行放得下整行。 */
    private fun assertFits(lines: List<String>, room: Int, button: Int, beside: Int, m: (String) -> Int) {
        lines.forEachIndexed { i, l ->
            val limit = if (button > 0 && i >= lines.size - beside) room - button else room
            assertTrue("第 $i 行「$l」${m(l)} > $limit（$lines）", m(l) <= limit)
        }
    }

    /** 没截的时候每一格都在、先后不变。 */
    private fun assertKeepsCells(parts: List<String>, r: FooterRows) {
        val got = r.lines.joinToString(SEP) { it.removePrefix(WRAP_LEAD) }.split(SEP)
        assertEquals(parts.size, got.size)
        assertEquals(parts.filterIndexed { i, _ -> i != 1 }, got.filterIndexed { i, _ -> i != 1 })
    }

    companion object {
        /** 44dp 见方的触摸范围（密度 3）和字到按钮的间距 8dp。 */
        const val TOUCH = 132
        const val GAP = 24
        val SCALES = listOf(1.0, 1.15, 1.3)
    }
}
