package io.github.miyu_agent.litemiyu.ui.chat

import io.github.miyu_agent.litemiyu.ui.chat.TurnFooterTest.Companion.BUTTON
import io.github.miyu_agent.litemiyu.ui.chat.TurnFooterTest.Companion.FULL
import io.github.miyu_agent.litemiyu.ui.chat.TurnFooterTest.Companion.MAGPIE
import io.github.miyu_agent.litemiyu.ui.chat.TurnFooterTest.Companion.MODEL
import io.github.miyu_agent.litemiyu.ui.chat.TurnFooterTest.Companion.PHONE
import io.github.miyu_agent.litemiyu.ui.chat.TurnFooterTest.Companion.REAL
import io.github.miyu_agent.litemiyu.ui.chat.TurnFooterTest.Companion.fake
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 一轮下面那一行里的「C68%」改成和输入框下面那一行一样的带文字的写法（docs/02 第二十节）：「13.9k · 缓存命中 68%」，放不下（缩短能少折一行）
 * 时缩成「缓存 68%」；别的格子、折行的规矩（只在「 · 」处折、给按钮留宽度）照旧。
 */
class FooterHitTest {
    private val zh = { p: List<String> -> footerCells(p, { "缓存命中 $it%" }, { "缓存 $it%" }) }
    private val en = { p: List<String> -> footerCells(p, { "Cache hits $it%" }, { "Cache $it%" }) }

    @Test
    fun theTokensPartSplitsIntoTwoCells() {
        val c = zh(REAL)
        assertEquals(listOf("13:20", MODEL, "7m 42s", "66.2k", "缓存命中 95%", "127 tok/s"), c.parts)
        assertEquals(4, c.hitAt)
        assertEquals("缓存 95%", c.short)
        // 旧的核心（没有用量明细）、被打断的一轮：没有这一格，原样
        val old = listOf("18:36", "deepseek/deepseek-v4.1-flash", "9.4s")
        assertEquals(FooterCells(old), zh(old))
        assertEquals(FooterCells(listOf("已中断")), zh(listOf("已中断")))
    }

    @Test
    fun theShortFormOnlyWhenItSavesALine() {
        val m = fake(1.0)
        val c = zh(MAGPIE)
        // 很宽：一行放得下，照全写
        val wide = footerRowsHit(c, 1, 5000, BUTTON, m)
        assertEquals(1, wide.lines.size)
        assertTrue(wide.lines[0].contains("缓存命中 0%"))
        // 找一个宽度：全写要折、缩短了不用折，就用缩短的
        val full = c.parts.joinToString(SEP)
        val short = c.parts.toMutableList().also { it[c.hitAt] = c.short!! }.joinToString(SEP)
        val room = m(short) + BUTTON
        assertTrue(m(full) + BUTTON > room)
        val r = footerRowsHit(c, 1, room, BUTTON, m)
        assertEquals(listOf(short), r.lines)
        // 缩短了也省不了一行：照全写（不平白缩写）
        val narrow = footerRowsHit(c, 1, PHONE / 2, BUTTON, m)
        val plain = footerRows(c.parts, 1, PHONE / 2, BUTTON, m)
        if (narrow.lines.size == plain.lines.size) assertEquals(plain, narrow)
    }

    @Test
    fun onAPhoneNothingRunsUnderTheButtonsAtEveryFontScale() {
        // 1080 宽、两个按钮（复制、重做），字体 1.0/1.15/1.3、中英文、最长的模型名：每一行（按钮盖住的最后几行减掉按钮的宽）都放得下，
        // 折下来的行以「· 」打头，没有被截掉的字（不出现「…」）
        for (scale in listOf(1.0, 1.15, 1.3)) {
            val m = fake(scale)
            for ((name, cells) in listOf("zh" to zh(MAGPIE), "en" to en(MAGPIE), "zh-real" to zh(REAL), "en-real" to en(REAL))) {
                val model = cells.parts.indexOf(FULL).takeIf { it >= 0 } ?: cells.parts.indexOf(MODEL)
                val r = footerRowsHit(cells, model, PHONE, BUTTON * 2, m, beside = 2)
                r.lines.forEachIndexed { i, l ->
                    val limit = if (i >= r.lines.size - 2) PHONE - BUTTON * 2 else PHONE
                    assertTrue("$name 字体 $scale 第 $i 行：$l", m(l) <= limit)
                    assertFalse("$name 字体 $scale：$l", l.contains(ELLIPSIS))
                    if (i > 0) assertTrue(l.startsWith(WRAP_LEAD))
                }
                assertTrue("$name 字体 $scale：缓存那一格在", r.lines.any { it.contains("%") })
            }
        }
    }
}
