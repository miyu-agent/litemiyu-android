package io.github.miyu_agent.litemiyu.ui.chat

import androidx.compose.foundation.lazy.LazyListState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 收起以后不留空白、视口落在收起的那一项上（[PinLand]，docs/02 第十一节第 4 条，帮手一百五十七）。数取自模拟器上量的那一遍
 * （h157 runs/rel-think：两百行的思考铺开全文，滑到末尾点全文收起；视口上沿在窗口里 168 像素，那一段打头那一行在它上面约一万一千像素）。
 */
class PinLandTest {
    @Test
    fun `被点的那一行在视口上面：差多少落多少（落到上沿留的边下面）`() {
        assertEquals(11168f, PinLand.above(rowTop = -11000f, viewTop = 168f, margin = 0f), 0f)
        assertEquals(11268f, PinLand.above(rowTop = -11000f, viewTop = 168f, margin = 100f), 0f)
    }

    @Test
    fun `被点的那一行在屏幕上（点的就是它）：不落，照旧钉在原地`() {
        assertEquals(0f, PinLand.above(rowTop = 400f, viewTop = 168f, margin = 0f), 0f)
        assertEquals(0f, PinLand.above(rowTop = 168f, viewTop = 168f, margin = 0f), 0f)
        assertEquals(0f, PinLand.above(rowTop = null, viewTop = 168f, margin = 0f), 0f)
    }

    @Test
    fun `收起的那几帧：还能落的先不补，落够了剩下的照旧钉`() {
        // 这一帧上面收矮了 3000，还能落 11168：全不补
        assertEquals(PinLand.Take(0f, 8168f), PinLand.take(-3000f, 8168f + 3000f))
        // 这一帧收矮了 3000，只能再落 1000：补 2000（被点的那一行到了上沿以后不再往下走）
        assertEquals(PinLand.Take(-2000f, 0f), PinLand.take(-3000f, 1000f))
        // 落完了的：整截照旧钉
        assertEquals(PinLand.Take(-3000f, 0f), PinLand.take(-3000f, 0f))
    }

    @Test
    fun `变高的（点开）不动落的那一截`() {
        assertEquals(PinLand.Take(500f, 200f), PinLand.take(500f, 200f))
    }

    @Test
    fun `钉完了：没在跑、垫着的比该垫的多，收掉；在跑的留着等接下来的字填`() {
        assertTrue(PinLand.releaseAfter(running = false, padGoal = 1200, basePad = 0, kept = false))
        assertFalse(PinLand.releaseAfter(running = true, padGoal = 1200, basePad = 0, kept = false))
        // 不满一屏、最老的那一行靠上要垫的那一截不算多
        assertFalse(PinLand.releaseAfter(running = false, padGoal = 300, basePad = 300, kept = false))
        // 重做、编辑记着位置的照它的规矩收
        assertFalse(PinLand.releaseAfter(running = false, padGoal = 1200, basePad = 0, kept = true))
    }

    @Test
    fun `钉着的时候走表不睡：钉完以后内容不再变，也要再对一次账收空白`() {
        // h157 实测：收起的过渡走完以后列表不再重排，钉完的那一支（定跟不跟、收空白）一直不走，底下空着 991 像素
        val f = Follower(LazyListState())
        f.pinFor(0L)
        assertTrue(f.pinning)
        assertTrue(f.busy())
    }
}
