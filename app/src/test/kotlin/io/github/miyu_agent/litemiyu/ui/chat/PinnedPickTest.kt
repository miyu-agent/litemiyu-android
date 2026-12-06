package io.github.miyu_agent.litemiyu.ui.chat

import androidx.compose.foundation.lazy.LazyListItemInfo
import io.github.miyu_agent.litemiyu.engine.ChatItem
import io.github.miyu_agent.litemiyu.engine.TurnOutcome
import io.github.miyu_agent.litemiyu.markdown.Inline
import io.github.miyu_agent.litemiyu.markdown.MdBlock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 往上翻时顶上钉哪一句（[PinnedPick]，终端 `ui/pinned.rs` 的 `said_above`）。视口高 1000，顶上那一条盖住 100。 */
class PinnedPickTest {
    private fun row(key: Any, offset: Int, size: Int) = object : LazyListItemInfo {
        override val index = 0
        override val key = key
        override val offset = offset
        override val size = size
        override val contentType: Any? = null
    }

    private val items = listOf(
        ChatItem.User("u1", "第一句🍎\n第二行", 0, turn = 2),
        ChatItem.Answer("t1.0", MdBlock.Paragraph(listOf(Inline.Text("一段很长的回答😀"))), false),
        ChatItem.Footer("f1", 1, null, 1, TurnOutcome.Done),
        ChatItem.User("u2", "第二句🚀", 0, turn = 5),
        ChatItem.Answer("t2.0", MdBlock.Paragraph(listOf(Inline.Text("又一段"))), false),
    )

    @Test
    fun theSentenceAboveTheTopRowIsPinnedOnceItIsGone() {
        // 回答 t1.0 从视口上面 -500 一直到 900（下沿离视口下沿 100）；u1 整句在 -560 ~ -500
        val rows = listOf(row("u1", 1500, 60), row("t1.0", 100, 1400), row("f1", 60, 40))
        assertEquals("u1", PinnedPick.pick(items, rows, 1000, 0f, 100f)?.key)
    }

    @Test
    fun aSentenceStillShowingBelowTheCoverIsNotPinned() {
        // u1 的下沿在 150，还露在顶上那一条下面
        val rows = listOf(row("u1", 850, 60), row("t1.0", 100, 750))
        assertNull(PinnedPick.pick(items, rows, 1000, 0f, 100f))
        // 列表画的时候往上挪了 60：下沿到 90，算盖住了
        assertEquals("u1", PinnedPick.pick(items, rows, 1000, -60f, 100f)?.key)
    }

    @Test
    fun whenTheTopRowIsASentenceNothingIsPinned() {
        val rows = listOf(row("u2", 700, 400), row("t2.0", 0, 700))
        assertNull(PinnedPick.pick(items, rows, 1000, 0f, 100f))
    }

    @Test
    fun theNearestSentenceAboveIsTheOne() {
        val rows = listOf(row("f1", 1050, 40), row("u2", 990, 60), row("t2.0", 0, 990))
        assertEquals("u2", PinnedPick.pick(items, rows, 1000, 0f, 100f)?.key)
    }

    @Test
    fun aViewportTooShortForThePinKeepsAllOfItForText() {
        // 横屏键盘开着：视口只有 250（顶上那一条 100 的两倍半），u1 早就整句在上面了也不钉，正文多露出来；够三条高（300）照常钉
        val rows = listOf(row("u1", 750, 60), row("t1.0", 0, 750))
        assertNull(PinnedPick.pick(items, rows, 250, 0f, 100f))
        val tall = listOf(row("u1", 800, 60), row("t1.0", 0, 800))
        assertEquals("u1", PinnedPick.pick(items, tall, 300, 0f, 100f)?.key)
    }

    @Test
    fun aShortViewportLeavesNoRoomAboveAStoppedReply() {
        // 横屏键盘开着视口 114 像素、钉着那一条 126：停住的长回答第一行不往下让（让了就落在视口外面）；够三条高照常让
        assertEquals(0f, PinnedPick.margin(114, 126f), 0f)
        assertEquals(0f, PinnedPick.margin(377, 126f), 0f)
        assertEquals(126f, PinnedPick.margin(378, 126f), 0f)
        assertEquals(126f, PinnedPick.margin(1300, 126f), 0f)
    }
}
