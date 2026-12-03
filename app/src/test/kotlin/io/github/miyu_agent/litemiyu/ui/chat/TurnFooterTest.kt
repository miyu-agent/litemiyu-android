package io.github.miyu_agent.litemiyu.ui.chat

import org.junit.Assert.assertEquals
import org.junit.Test

/** 一轮下面那一行：放不下时只从中间省略模型那一段，先认出是哪一段。 */
class TurnFooterTest {
    @Test
    fun theModelPartIsFoundByNameOrBySlash() {
        val parts = listOf("19:46", "deepseek/deepseek-v4.1-flash", "16.9s", "13.9k(C68%)", "101 tok/s")
        assertEquals(1, modelIndex(parts, "deepseek/deepseek-v4.1-flash"))
        assertEquals(1, modelIndex(parts, "deepseek-v4.1-flash"))
        assertEquals(1, modelIndex(parts, null))
        assertEquals(-1, modelIndex(listOf("已中断"), null))
    }
}
