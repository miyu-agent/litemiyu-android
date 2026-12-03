package io.github.miyu_agent.litemiyu.ui.chat

import io.github.miyu_agent.litemiyu.acp.TurnUsage
import io.github.miyu_agent.litemiyu.engine.ChatItem
import io.github.miyu_agent.litemiyu.engine.TurnOutcome
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 一轮怎么结束，收尾行写什么（照终端 transcript/turn.rs）：做完的照核心写的几段；被打断的只有「已中断」；出错的没有收尾行。 */
class FooterOutcomeTest {
    private fun usage(parts: List<String>) = TurnUsage(parts, null, "magpie/opencode-go/deepseek-v4.1-flash", null, null, null, null, null, null)

    private fun footer(outcome: TurnOutcome, parts: List<String>? = null) =
        ChatItem.Footer("f1", 0L, "magpie/opencode-go/deepseek-v4.1-flash", 12_000, outcome, parts?.let(::usage), "回答🙂")

    @Test
    fun aFinishedTurnUsesWhatTheCoreWrote() {
        val parts = listOf("19:46", "magpie/opencode-go/deepseek-v4.1-flash", "12s", "1.2k(C50%)")
        assertEquals(parts, footerParts(footer(TurnOutcome.Done, parts), "已中断"))
    }

    @Test
    fun anInterruptedTurnIsOneRowThatSaysSoAndNothingElse() {
        // 核心给的「已中断」一段、旧核心什么都不给：都只写「已中断」，不再跟时刻、模型、用时
        assertEquals(listOf("已中断"), footerParts(footer(TurnOutcome.Cancelled, listOf("已中断")), "已中断"))
        assertEquals(listOf("已中断"), footerParts(footer(TurnOutcome.Cancelled), "已中断"))
        assertEquals(listOf("Interrupted"), footerParts(footer(TurnOutcome.Cancelled), "Interrupted"))
    }

    @Test
    fun aFailedTurnHasNoFooterRowOnlyTheReason() {
        assertNull(footerParts(footer(TurnOutcome.Failed("HTTP 500：供应商出错了", "provider")), "已中断"))
    }
}
