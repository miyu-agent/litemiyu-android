package io.github.miyu_agent.litemiyu.ui.chat

import io.github.miyu_agent.litemiyu.ui.chat.TurnFooterTest.Companion.fake
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 输入框下面的状态行：模型名放不下时省略号在前面、留住尾巴，再去掉「· 供应商」；右边先收花费、再收缓存命中率，
 * 圆环和累计 token 一直留着。量字宽用 [TurnFooterTest.fake]；真机 1080 宽时这一行可用 1056 px（两边各 4dp），
 * 左边的内边距（24dp = 72 px）先扣掉，右边每一种的宽度连内边距、圆环（20dp）一起算。
 */
class StatusFitTest {
    private fun left(m: (String) -> Int) = { n: String, p: String?, e: String? -> m(n + listOfNotNull(p, e).joinToString("") { SEP + it }) }

    private fun rights(m: (String) -> Int, vararg texts: String) = texts.map { 72 + 60 + m(it) }

    private val real = arrayOf("Σ126.2k(C88%) · $0.00", "Σ126.2k(C88%)", "Σ126.2k")

    @Test
    fun aShortNameShowsEverything() {
        val m = fake(1.0)
        assertEquals(StatusFit("m1", "fake", "high", 0), statusFit("m1", "fake", "high", rights(m, *real), 984, left(m)))
    }

    @Test
    fun theRealModelKeepsItsTailAndTheProviderFirst() {
        val m = fake(1.0)
        // 右边全部 510 px，左边剩 474：「…deepseek-v4.1-flash · magpie」要 540，放不下；收掉花费（右边 366），
        // 左边剩 618：「 · magpie」162、省略号 36，模型名留 23 个字符。
        val fit = statusFit(NAME, "magpie", null, rights(m, *real), 984, left(m))
        assertEquals(StatusFit("…-go/deepseek-v4.1-flash", "magpie", null, 1), fit)
        // 再宽一点，花费也留得住：右边全部，模型名留着整个最后一段。
        val wide = statusFit(NAME, "magpie", null, rights(m, *real), 510 + 540, left(m))
        assertEquals(StatusFit("…deepseek-v4.1-flash", "magpie", null, 0), wide)
    }

    @Test
    fun narrowerItDropsTheCostThenTheProviderThenTheHitRateThenTheEffort() {
        val m = fake(1.0)
        val seen = mutableListOf<Int>()
        for (room in 1400 downTo 300 step 3) {
            val fit = statusFit(NAME, "magpie", "high", rights(m, *real), room, left(m))
            val where = "$room → $fit"
            val rank = when {
                fit.provider != null && fit.right == 0 -> 0
                fit.provider != null && fit.right == 1 -> 1
                fit.provider == null && fit.effort != null && fit.right == 1 -> 2
                fit.provider == null && fit.effort != null && fit.right == 2 -> 3
                fit.provider == null && fit.effort == null && fit.right == 2 -> 4
                else -> error(where)
            }
            assertTrue(where, seen.isEmpty() || rank >= seen.last())
            seen += rank
            // 模型名总是原样或者留着尾巴，至少 12 个字符。
            val tail = fit.name.removePrefix(ELLIPSIS)
            assertTrue(where, NAME.endsWith(tail) && (tail == NAME || tail.length >= MIN_KEEP))
            // 最后一步以前，最后一个斜杠后面的那一段整个留着。
            if (rank < 4) assertTrue(where, tail.endsWith("deepseek-v4.1-flash"))
            if (room >= 72 + 60 + m("Σ126.2k") + m(ELLIPSIS + NAME.takeLast(MIN_KEEP))) {
                assertTrue(where, m(fit.name + listOfNotNull(fit.provider, fit.effort).joinToString("") { SEP + it }) <= room - rights(m, *real)[fit.right])
            }
        }
        assertEquals(listOf(0, 1, 2, 3, 4), seen.distinct())
    }

    @Test
    fun atTheLargestFontTheNameStillKeepsTwelveCharactersAndTheTotalStays() {
        val m = fake(2.0)
        val fit = statusFit(NAME, "magpie", null, rights(m, *real), 984, left(m))
        assertNull(fit.provider)
        assertEquals(2, fit.right)
        assertTrue(fit.name, fit.name.startsWith(ELLIPSIS) && fit.name.length - 1 >= MIN_KEEP && NAME.endsWith(fit.name.drop(1)))
    }

    @Test
    fun aChineseNameKeepsItsTail() {
        val m = fake(1.3)
        val name = "通义千问/通义千问-长上下文增强版-二〇二六年冬季"
        val fit = statusFit(name, "本地", null, rights(m, *real), 984, left(m))
        val tail = fit.name.removePrefix(ELLIPSIS)
        assertTrue(fit.toString(), fit.name.startsWith(ELLIPSIS) && name.endsWith(tail) && tail.codePointCount(0, tail.length) >= MIN_KEEP)
    }

    @Test
    fun withoutTheCostTheRightSideHasFewerChoicesAndNothingDangles() {
        // 核心在花费是 0 时不给那一段：右边只剩两种，下标不会越过最后一种。
        val m = fake(1.0)
        val fit = statusFit(NAME, "magpie", null, rights(m, "Σ126.2k(C88%)", "Σ126.2k"), 600, left(m))
        assertTrue(fit.toString(), fit.right in 0..1)
        // 右边什么都没有（还没用过）：左边独占整行。
        assertEquals(StatusFit(NAME, "magpie", null, 0), statusFit(NAME, "magpie", null, listOf(0), 984, left(m)))
        assertEquals(StatusFit(NAME, "magpie", null, 0), statusFit(NAME, "magpie", null, emptyList(), 984, left(m)))
    }

    private companion object {
        const val NAME = "opencode-go/deepseek-v4.1-flash"
    }
}
