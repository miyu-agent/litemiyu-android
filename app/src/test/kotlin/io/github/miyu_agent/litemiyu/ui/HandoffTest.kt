package io.github.miyu_agent.litemiyu.ui

import io.github.miyu_agent.litemiyu.ui.Handoff.Finish
import io.github.miyu_agent.litemiyu.ui.Handoff.Owner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 横着拖归谁的后一半（docs/02 第十八节）：代码块、表格先吃；滚到头了、手指还在往同一个方向拖，剩下的才交给右侧边栏（往左）、
 * 会话列表（往右，松手时定）。数字是像素，手指往右为正；起滑距离 24，抽屉 1080 宽，速度门槛 1200 像素每秒。
 */
class HandoffTest {
    private val slop = 24f
    private val width = 1080f
    private val threshold = 1200f

    private fun fresh() = Handoff().apply { start(slop) }

    @Test
    fun whileTheBlockStillScrollsNothingIsHandedOver() {
        val h = fresh()
        // 往左拖，代码块一直吃得下：剩下的都是 0
        repeat(20) { assertFalse(h.leftover(consumedX = -15f, dx = 0f, hasSide = true)) }
        assertEquals(Owner.NONE, h.owner)
        assertEquals(Finish.NOTHING, h.finish(velocityX = -3000f, drawerWidth = width, threshold = threshold))
        assertFalse(h.takeFling())
    }

    @Test
    fun aLeftDragPastTheEndGoesToTheSidePanelOnceItAddsUpToTheSlop() {
        val h = fresh()
        // 这一下吃了一半就到头了，剩 -10；再两下都没吃
        assertFalse(h.leftover(-5f, -10f, hasSide = true))
        assertFalse(h.leftover(0f, -10f, hasSide = true))
        assertTrue(h.leftover(0f, -10f, hasSide = true))
        assertEquals(Owner.SIDE, h.owner)
        // 已经交了：再来的不重复交
        assertFalse(h.leftover(0f, -10f, hasSide = true))
        assertEquals(Finish.RELEASE_SIDE, h.finish(-500f, width, threshold))
        // 松手以后那一下甩不给代码块，只吃一次
        assertTrue(h.takeFling())
        assertFalse(h.takeFling())
        assertEquals(Owner.NONE, h.owner)
    }

    @Test
    fun withoutASidePanelALeftDragStaysWithTheBlock() {
        val h = fresh()
        repeat(10) { assertFalse(h.leftover(0f, -10f, hasSide = false)) }
        assertEquals(Owner.NONE, h.owner)
        assertEquals(Finish.NOTHING, h.finish(-3000f, width, threshold))
    }

    @Test
    fun theBlockScrollingAgainOrTheFingerTurningBackStartsTheCountOver() {
        val h = fresh()
        h.leftover(0f, -20f, hasSide = true)
        // 往回拖，代码块又吃了：连着的那一截断了
        h.leftover(8f, 0f, hasSide = true)
        assertEquals(0f, h.rest)
        assertFalse(h.leftover(0f, -20f, hasSide = true))
        // 换了方向（往右、已经在最左边）：往左那一截不算
        h.leftover(0f, 5f, hasSide = true)
        assertEquals(5f, h.rest)
        assertEquals(Owner.NONE, h.owner)
    }

    @Test
    fun aRightDragPastTheStartOpensTheSessionListOnReleaseWhenFastOrFarEnough() {
        // 快：过了速度门槛
        var h = fresh()
        repeat(4) { h.leftover(0f, 10f, hasSide = true) }
        assertEquals(Finish.OPEN_DRAWER, h.finish(1500f, width, threshold))
        assertTrue(h.takeFling())
        // 慢、只拖了一点：不开
        h = fresh()
        repeat(4) { h.leftover(0f, 10f, hasSide = true) }
        assertEquals(Finish.NOTHING, h.finish(100f, width, threshold))
        assertFalse(h.takeFling())
        // 慢、但拖过了抽屉宽的一半：开
        h = fresh()
        repeat(60) { h.leftover(0f, 10f, hasSide = true) }
        assertEquals(Finish.OPEN_DRAWER, h.finish(0f, width, threshold))
        // 快、但往回甩：不开
        h = fresh()
        repeat(60) { h.leftover(0f, 10f, hasSide = true) }
        assertEquals(Finish.NOTHING, h.finish(-1500f, width, threshold))
    }

    @Test
    fun lessThanTheSlopNeverOpensAnything() {
        val h = fresh()
        h.leftover(0f, 20f, hasSide = true)
        assertEquals(Finish.NOTHING, h.finish(5000f, width, threshold))
        val k = fresh()
        k.leftover(0f, -20f, hasSide = true)
        assertEquals(Owner.NONE, k.owner)
        assertEquals(Finish.NOTHING, k.finish(-5000f, width, threshold))
    }

    @Test
    fun eachGestureStartsClean() {
        val h = fresh()
        repeat(3) { h.leftover(0f, -10f, hasSide = true) }
        assertEquals(Owner.SIDE, h.owner)
        h.start(slop)
        assertEquals(Owner.NONE, h.owner)
        assertEquals(0f, h.rest)
        assertFalse(h.takeFling())
    }

    @Test
    fun leftoversArrivingAfterReleaseAreIgnoredUntilTheNextGesture() {
        val h = fresh()
        repeat(3) { h.leftover(0f, -10f, hasSide = true) }
        assertEquals(Finish.RELEASE_SIDE, h.finish(-2000f, width, threshold))
        // 松手以后里面才把最后几下交上来：不再交给侧边栏
        assertFalse(h.leftover(0f, -42f, hasSide = true))
        assertFalse(h.leftover(0f, -42f, hasSide = true))
        assertEquals(Owner.NONE, h.owner)
        assertEquals(0f, h.rest)
        // 没按下过（还没有手势）时同样不算
        val k = Handoff()
        assertFalse(k.leftover(0f, -100f, hasSide = true))
        assertEquals(Owner.NONE, k.owner)
        // 下一下手势照常
        h.start(slop)
        repeat(3) { h.leftover(0f, -10f, hasSide = true) }
        assertEquals(Owner.SIDE, h.owner)
    }
}
