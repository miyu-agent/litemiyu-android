package io.github.miyu_agent.litemiyu.ui.chat

import io.github.miyu_agent.litemiyu.ui.chat.SummaryFit.ClipLine
import io.github.miyu_agent.litemiyu.ui.chat.SummaryFit.ClipTitle
import io.github.miyu_agent.litemiyu.ui.chat.SummaryFit.Whole
import org.junit.Assert.assertEquals
import org.junit.Test

class SummaryFitTest {
    @Test
    fun fitsWhole() {
        assertEquals(Whole, SummaryFit.of(null, 300f, 300f, 30f))
        assertEquals(Whole, SummaryFit.of(100f, 200f, 320f, 30f))
    }

    @Test
    fun clipsTitleFirstKeepingCountsAndTime() {
        // 「检查 Gradle 的守护进程状态 · 执行了 6 条命令 · 3 个错误 · 9s」：短标题让出位置，后面的都留着
        assertEquals(ClipTitle(120f), SummaryFit.of(260f, 240f, 360f, 30f))
    }

    @Test
    fun clipsWholeLineWhenTitleCannotKeepTwoChars() {
        assertEquals(ClipLine, SummaryFit.of(260f, 340f, 360f, 30f))
    }

    @Test
    fun clipsWholeLineWithoutTitle() {
        // 「执行了 6 条命令 · 2 处编辑 +17 -1 · 3 个工具 · 5 次思考 · 3 个错误 · 9s」比一行宽、没有短标题：从末尾截
        assertEquals(ClipLine, SummaryFit.of(null, 520f, 360f, 30f))
    }
}
