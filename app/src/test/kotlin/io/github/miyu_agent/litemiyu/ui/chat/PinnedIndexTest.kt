package io.github.miyu_agent.litemiyu.ui.chat

import androidx.compose.foundation.lazy.LazyListItemInfo
import io.github.miyu_agent.litemiyu.engine.ChatItem
import io.github.miyu_agent.litemiyu.engine.TurnOutcome
import io.github.miyu_agent.litemiyu.markdown.Inline
import io.github.miyu_agent.litemiyu.markdown.MdBlock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/**
 * 挑钉哪一句的表跟着列表变（[PinnedIndex]，NJ-2）：同一组列表和看得见的几行，现在的 [PinnedPick.pick]（一份表一直用下去）和改以前的写法
 * （每次现建整张表，[oldPick]，原样抄在下面）挑出来的一样。列表一份一份地变：末尾加几行、在长的那一行换新的实例、撤回去掉后面一截、
 * 中间一行换了、切到别的会话整份换掉、滚动中途列表变了而看得见的几行还是上一份的（有的 key 已经没了）、列表外的几行（垫底的空白、三个球）。
 */
class PinnedIndexTest {
    /** 改以前的 [PinnedPick.pick]（main 1ab12d8），只为对照。 */
    private fun oldPick(items: List<ChatItem>, rows: List<LazyListItemInfo>, view: Int, shown: Float, cover: Float): ChatItem.User? {
        if (view < cover * PinnedPick.MIN_VIEW_COVERS) return null
        val at = HashMap<Any, Int>(items.size * 2)
        items.forEachIndexed { i, it -> at[it.key] = i }
        var top: Int? = null
        var topY = Float.MAX_VALUE
        val bottoms = HashMap<Int, Float>()
        for (r in rows) {
            val i = at[r.key] ?: continue
            val bottom = view - r.offset + shown
            val upper = bottom - r.size
            bottoms[i] = bottom
            if (bottom > cover && upper < topY) {
                topY = upper
                top = i
            }
        }
        val t = top ?: return null
        val u = (t downTo 0).firstOrNull { items[it] is ChatItem.User } ?: return null
        if (u == t) return null
        val b = bottoms[u]
        if (b != null && b > cover) return null
        return items[u] as ChatItem.User
    }

    private fun row(index: Int, key: Any, offset: Int, size: Int) = object : LazyListItemInfo {
        override val index = index
        override val key = key
        override val offset = offset
        override val size = size
        override val contentType: Any? = null
    }

    private var serial = 0

    private fun item(r: Random, turn: Int): ChatItem = when (r.nextInt(6)) {
        0, 1 -> ChatItem.User("u$turn.${serial++}", "第 $turn 句🙂\n第二行", 0, turn = turn.toLong())
        2 -> ChatItem.Answer("t$turn.${serial++}", MdBlock.Paragraph(listOf(Inline.Text("一段回答😀 $serial"))), r.nextBoolean())
        3 -> ChatItem.Footer("f$turn.${serial++}", 1, "magpie/opencode-go/deepseek-v4.1-flash", 1, TurnOutcome.Done)
        4 -> ChatItem.Woke("w$turn.${serial++}", listOf("定时的任务醒了"))
        else -> ChatItem.Notice("n${serial++}", "上下文已压缩：6517 → 1813。")
    }

    /** 下一份列表（同 Engine 每次交一份新的 ArrayList）。 */
    private fun next(r: Random, old: List<ChatItem>): List<ChatItem> {
        val out = ArrayList(old)
        when (r.nextInt(10)) {
            0, 1, 2 -> repeat(r.nextInt(1, 6)) { out += item(r, out.size / 8) }
            3, 4 -> if (out.isNotEmpty()) {
                // 在长的那一行换新的实例（key 不变）
                val last = out.last()
                out[out.size - 1] = if (last is ChatItem.Answer) last.copy(live = !last.live) else last
            }
            5 -> if (out.isNotEmpty()) repeat(r.nextInt(out.size) + 1) { if (out.isNotEmpty()) out.removeAt(out.size - 1) }
            6 -> if (out.isNotEmpty()) out[r.nextInt(out.size)] = item(r, 7)
            7 -> if (r.nextInt(4) == 0) return List(r.nextInt(0, 60)) { item(r, it / 6) }
            8 -> if (out.isNotEmpty() && r.nextInt(6) == 0) out += out[r.nextInt(out.size)] // 重复的 key（列表不该有，照样要和现建一样）
            9 -> if (out.size > 2) out.add(r.nextInt(out.size), item(r, 3))
        }
        return out
    }

    /** 看得见的几行：倒着排（第 0 行是垫底的空白），从 [from] 往上连着几行；[stale] 是上一份列表（滚动中途列表变了）。 */
    private fun rows(r: Random, items: List<ChatItem>, stale: List<ChatItem>): List<LazyListItemInfo> {
        val src = if (r.nextInt(4) == 0) stale else items
        val out = ArrayList<LazyListItemInfo>()
        var bottom = r.nextInt(-200, 300)
        if (r.nextBoolean()) out += row(0, Follower.PAD_KEY, 0, r.nextInt(1, 300))
        if (r.nextInt(5) == 0) out += row(1, "waiting", 0, 40)
        if (src.isEmpty()) return out
        var k = src.size - 1 - r.nextInt(src.size)
        while (k >= 0 && bottom < 1400) {
            val size = r.nextInt(20, 500)
            out += row(src.size - k + 1, src[k].key, bottom, size)
            bottom += size
            k--
        }
        return out
    }

    @Test
    fun theSameSentenceAsBuildingTheWholeTableEveryFrame() {
        var compared = 0
        var pinned = 0
        repeat(200) { seed ->
            val r = Random(seed)
            val index = PinnedIndex()
            var items: List<ChatItem> = emptyList()
            repeat(300) {
                val stale = items
                items = next(r, items)
                // 同一份列表滚几帧，再换下一份
                repeat(r.nextInt(1, 4)) {
                    val rows = rows(r, items, stale)
                    val view = if (r.nextInt(8) == 0) r.nextInt(100, 300) else 1000
                    val shown = r.nextInt(-80, 80).toFloat()
                    val want = oldPick(items, rows, view, shown, 100f)
                    assertEquals(want, PinnedPick.pick(items, rows, view, shown, 100f, index))
                    compared++
                    if (want != null) pinned++
                }
            }
        }
        assertTrue(compared > 100_000)
        // 真的挑出过不少句（不是一直都是 null 的两边相等）
        assertTrue("pinned=$pinned", pinned > compared / 20)
    }

    @Test
    fun aLongListOnlyRebuildsWhatChanged() {
        // 3000 轮那么长（3 万多行）：一份表一直用，末尾在长、撤回一截、整份换掉，都和现建一样
        val r = Random(7)
        val index = PinnedIndex()
        var items: List<ChatItem> = List(35_000) { item(r, it / 12) }
        for (step in 0 until 40) {
            items = when (step % 4) {
                0 -> items + item(r, 9999)
                1 -> ArrayList(items).also { it[it.size - 1] = (it.last() as? ChatItem.Answer)?.copy(live = false) ?: it.last() }
                2 -> items.subList(0, items.size - 50).toList()
                else -> items + List(30) { item(r, 9999) }
            }
            for (from in listOf(0, 17, 500, 20_000, items.size - 6)) {
                val rows = (0 until 6).map { j -> row(from + j + 1, items[items.size - 1 - from - j].key, j * 300 - 50, 300) }
                assertEquals(oldPick(items, rows, 1000, 0f, 100f), PinnedPick.pick(items, rows, 1000, 0f, 100f, index))
            }
        }
    }
}
