package io.github.miyu_agent.litemiyu.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 核心写好的「Σ29.7k(C80%)」「13.9k(C68%)」拆成 token 数和命中率（终端 `usage_cell.total`、`done_row` 的写法；数不重算）。 */
class TokensHitTest {
    @Test
    fun theSessionTotalAndATurnsTokens() {
        assertEquals(TokensHit("29.7k", "80", sum = true), TokensHit.parse("Σ29.7k(C80%)"))
        assertEquals(TokensHit("120M", "99.4", sum = true), TokensHit.parse("Σ120M(C99.4%)"))
        assertEquals(TokensHit("12k", null, sum = true), TokensHit.parse("Σ12k"))
        assertEquals(TokensHit("13.9k", "68", sum = false), TokensHit.parse("13.9k(C68%)"))
        assertEquals(TokensHit("1.2k", "0", sum = false), TokensHit.parse(" 1.2k(C0%) "))
    }

    @Test
    fun otherSegmentsAreNotThisKind() {
        for (p in listOf("19:46", "deepseek/deepseek-v4.1-flash", "16.9s", "101 tok/s", "$0.00212", "¥0.01", "已中断", "13.9k", "C68%", "")) {
            assertNull(p, TokensHit.parse(p))
        }
    }
}
