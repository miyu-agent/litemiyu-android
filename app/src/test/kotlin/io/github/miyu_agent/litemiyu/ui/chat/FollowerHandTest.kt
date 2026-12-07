package io.github.miyu_agent.litemiyu.ui.chat

import androidx.compose.foundation.lazy.LazyListItemInfo
import androidx.compose.foundation.lazy.LazyListLayoutInfo
import androidx.compose.foundation.lazy.LazyListState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 跟随器对账（[Follower.measured]）和人的手（[HandScroll]、[Hand]）的先后（帮手一百二十二）：一轮在跑时点开前面一段、再点开一步的详情，
 * 人往下滚，不能被当成「内容自己挪了」钉回原处。列表的排版用假的 [LazyListLayoutInfo] 交进去（倒着排：offset 是从视口下沿量到这一行的下沿）。
 */
class FollowerHandTest {
    private class Row(override val index: Int, override val key: Any, override val offset: Int, override val size: Int) : LazyListItemInfo

    private class Info(override val visibleItemsInfo: List<LazyListItemInfo>) : LazyListLayoutInfo {
        override val viewportStartOffset = 0
        override val viewportEndOffset = VIEW
        override val totalItemsCount = 40
    }

    /** 往上翻着看：底下一截正文、展开了的那一段（比视口还高，点开了思考的全文）、你说的那句话；列表往底滚了 [scrolled] 像素。 */
    private fun layout(scrolled: Int) = Info(
        listOf(
            Row(3, "t1.3.2", -900 + scrolled, 400),
            Row(4, "t1.0", -500 + scrolled, 3000),
            Row(5, "u1", 2500 + scrolled, 293),
        ).filter { it.offset < VIEW && it.offset + it.size > 0 },
    )

    private fun follower(): Follower {
        val f = Follower(LazyListState())
        f.follow = false
        // 第一次排版直接到位，第二次是参照
        f.measured(layout(0))
        f.measured(layout(0))
        assertEquals(0f, f.scrollAsk)
        return f
    }

    @Test
    fun `展开的那一行比视口高，人拖了列表没重排，之后来了新内容重排，不把人拖的钉回去`() {
        val f = follower()
        // 人拖：列表自己在滚（这一段手势经过 HandScroll），可见的行没变，LazyList 只挪位置、不重排：measured 不跑，HandScroll 记下人滚到哪
        f.hand.drag(System.nanoTime())
        f.resync(layout(653))
        f.hand.lift()
        // 正文来了新的一块（在视口下面），列表重排：看得见的几行就在人拖到的地方
        f.measured(layout(653))
        assertEquals("人拖的不能被补回去", 0f, f.scrollAsk)
        assertEquals(0f, f.bridge)
    }

    @Test
    fun `不跟的时候内容自己挪了照旧钉住看着的`() {
        val f = follower()
        // 没有人的手：上面的内容自己长了 120（倒着排：看着的那几行被往上推），照旧补回去
        f.measured(layout(120))
        assertEquals(120f, f.scrollAsk)
    }

    @Test
    fun `钉着的时候人在详情里那一块上拖，交给列表的那一截不钉回去`() {
        val f = follower()
        // 点开一步：钉住被点的那一行
        f.pinFor(Tl.FOLD_MS + 200L)
        // 手指在差异卡片上拖，卡片里面滚到头，剩下的交给列表（dispatchRawDelta：列表自己不算在滚，当场重排）
        f.hand.drag(System.nanoTime())
        f.leave()
        f.measured(layout(300))
        assertEquals("人滚的不能被当成内容自己挪了", 0f, f.scrollAsk)
        assertEquals(0f, f.bridge)
        // 人拖的头一下放开了点开时的钉（网页 leave 清 hold）
        assertEquals(0L, f.pinUntil)
    }

    @Test
    fun `钉着、展开的过渡还在走，人一拖就放开，下一次对账不再照过渡续上`() {
        val f = follower()
        // 点开一步，展开的过渡一直在走（机器忙时过渡晚开始，MS-1 照它把钉往后挪）
        f.pinFor(Tl.FOLD_MS + 200L) { true }
        assertTrue(f.pinHeld(System.nanoTime()))
        f.hand.drag(System.nanoTime())
        f.leave()
        // 不清 pinMoving 的话这里照「过渡还在走」又续上 200 毫秒，人拖的被钉回
        assertFalse("人一拖，钉就放开", f.pinHeld(System.nanoTime()))
        f.resync(layout(300))
        f.hand.lift()
        f.measured(layout(300))
        assertEquals(0f, f.scrollAsk)
        assertEquals(0f, f.bridge)
    }

    @Test
    fun `人滚了列表没重排，最上面看得见的那一行也照人滚到的记`() {
        val f = follower()
        // 参照：展开的那一段（比视口高）的上沿离视口下沿 2500
        assertEquals("t1.0", f.reflow.topKey)
        assertEquals(2500f, f.reflow.topEdge)
        // 人甩到一半、最后几帧没重排：HandScroll 记下人滚到哪，往上翻着转屏时照这一行放（MS-4）
        f.hand.drag(System.nanoTime())
        f.resync(layout(653))
        assertEquals("t1.0", f.reflow.topKey)
        assertEquals(3153f, f.reflow.topEdge)
    }

    companion object {
        const val VIEW = 1669
    }
}
