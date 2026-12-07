package io.github.miyu_agent.litemiyu.ui.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 人的手（[Hand]，docs/02 第十一节第 4 条）：手指落在一步的详情里能自己滚的那一块上（命令的输出、差异卡片），里面滚到头剩下的交给列表，
 * 列表自己不算「在滚」（`isScrollInProgress` 是假），跟随器原来把这一截当成内容自己挪了、钉回原处（帮手一百二十二：一轮在跑时点开前面
 * 一段、再点开一步的详情，往下滚被瞬移回来）。
 */
class HandTest {
    private val ms = 1_000_000L

    @Test
    fun `钉着的时候人在里面那一块上拖，交给列表的也算人在滚`() {
        val h = Hand()
        // 点开一步以后（钉着），手指在差异卡片上往下拖：嵌套滚动的头一下
        assertTrue(h.drag(1_000 * ms))
        // 这一帧列表被挪了，可是列表自己不在滚（dispatchRawDelta）：要算人的，不能钉回去
        assertTrue(h.busy(1_016 * ms, listScrolling = false))
        assertTrue(h.busy(1_300 * ms, listScrolling = false))
    }

    @Test
    fun `一次手势只离开一次，结束以后下一次又是头一下`() {
        val h = Hand()
        assertTrue(h.drag(0))
        assertFalse(h.drag(16 * ms))
        assertFalse(h.drag(33 * ms))
        assertTrue(h.lift())
        assertFalse(h.busy(40 * ms, listScrolling = false))
        // 已经结束的不再算一次结束（handOff 只做一次）
        assertFalse(h.lift())
        assertTrue(h.drag(500 * ms))
    }

    @Test
    fun `抬手以后的惯性还算人的，惯性走完才不算`() {
        val h = Hand()
        h.drag(0)
        // 抬手：里面那块甩出去，惯性一帧一帧交给列表（来源不是手指）
        h.coast(600 * ms)
        h.coast(1_400 * ms)
        assertTrue(h.busy(1_500 * ms, listScrolling = false))
        h.lift()
        assertFalse(h.busy(1_516 * ms, listScrolling = false))
    }

    @Test
    fun `没在手势里时惯性不算`() {
        val h = Hand()
        h.coast(0)
        assertFalse(h.on)
        assertFalse(h.busy(16 * ms, listScrolling = false))
    }

    @Test
    fun `列表自己在拖、在甩照旧算`() {
        val h = Hand()
        assertTrue(h.busy(0, listScrolling = true))
    }

    @Test
    fun `往哪走照手指：往上推是往新的走，拖和惯性加在一起`() {
        val h = Hand()
        h.drag(0, -30f)
        h.drag(16 * ms, -40f)
        h.coast(200 * ms, -300f)
        assertEquals(-370f, h.dy, 0.01f)
        assertTrue(Hand.towardBottom(h.dy))
        // 下一次手势从 0 算
        h.lift()
        h.drag(500 * ms, 25f)
        assertEquals(25f, h.dy, 0.01f)
        assertFalse(Hand.towardBottom(h.dy))
    }

    @Test
    fun `先往下翻一点再往上推回来，照一共走了多少算`() {
        val h = Hand()
        h.drag(0, 120f)
        h.drag(16 * ms, -200f)
        assertTrue(Hand.towardBottom(h.dy))
    }

    @Test
    fun `已经在底上又往下甩、没挪动，算往底走：在底上接着跟最新的`() {
        assertTrue(Hand.towardBottom(0f))
        // 在底上往下甩一下，照 followAfter 接着跟（原来算成往上，不跟了，新来的字被钉在下沿外面）
        assertTrue(Anchor.followAfter(false, if (Hand.towardBottom(0f)) 2f else -2f, bottom = true))
    }

    @Test
    fun `收不到结束的手势过一会儿不再算，跟随器不会一直停着`() {
        val h = Hand()
        h.drag(0)
        // 手势中途那一块不在了（收起、换会话），onPostFling 不来
        assertTrue(h.busy(Hand.STALE_NS - 1, listScrolling = false))
        assertFalse(h.busy(Hand.STALE_NS, listScrolling = false))
        // 下一次手指一拖算新的一次（再离开一次）
        assertTrue(h.drag(Hand.STALE_NS + 5 * ms))
    }
}
