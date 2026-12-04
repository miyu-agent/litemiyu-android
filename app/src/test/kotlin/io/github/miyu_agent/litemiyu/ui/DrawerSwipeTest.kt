package io.github.miyu_agent.litemiyu.ui

import io.github.miyu_agent.litemiyu.ui.DrawerSwipe.Verdict
import org.junit.Assert.assertEquals
import org.junit.Test

/** 向右滑打开会话列表的门槛：往右、离水平不超过 30 度才给抽屉；竖着滚带一点斜、往左、斜得厉害的不给。 */
class DrawerSwipeTest {
    private val slop = 24f

    @Test
    fun nothingIsDecidedBeforeTheSlop() {
        assertEquals(Verdict.UNDECIDED, DrawerSwipe.decide(0f, 0f, slop))
        assertEquals(Verdict.UNDECIDED, DrawerSwipe.decide(23f, -23f, slop))
    }

    @Test
    fun aRightSwipeWithinThirtyDegreesOpens() {
        assertEquals(Verdict.OPEN, DrawerSwipe.decide(24f, 0f, slop))
        assertEquals(Verdict.OPEN, DrawerSwipe.decide(40f, 20f, slop)) // 约 26.6 度
        assertEquals(Verdict.OPEN, DrawerSwipe.decide(40f, -23f, slop)) // 约 29.9 度，往上斜
    }

    @Test
    fun verticalDiagonalAndLeftSwipesDoNot() {
        assertEquals(Verdict.OTHER, DrawerSwipe.decide(3f, 24f, slop)) // 竖着滚
        assertEquals(Verdict.OTHER, DrawerSwipe.decide(10f, -30f, slop)) // 竖着滚带一点斜
        assertEquals(Verdict.OTHER, DrawerSwipe.decide(30f, 20f, slop)) // 约 33.7 度
        assertEquals(Verdict.OTHER, DrawerSwipe.decide(30f, 30f, slop)) // 45 度
        assertEquals(Verdict.OTHER, DrawerSwipe.decide(-30f, 0f, slop)) // 往左
    }

    @Test
    fun aLeftSwipeOpensTheSidePanelOnlyWhenThereIsOne() {
        // 镜像的规矩：往左、离水平不超过 30 度（docs/02 第十八节）
        assertEquals(Verdict.SIDE, DrawerSwipe.decide(-24f, 0f, slop, side = true))
        assertEquals(Verdict.SIDE, DrawerSwipe.decide(-40f, 23f, slop, side = true)) // 约 29.9 度
        assertEquals(Verdict.OTHER, DrawerSwipe.decide(-30f, 20f, slop, side = true)) // 约 33.7 度
        assertEquals(Verdict.OTHER, DrawerSwipe.decide(-3f, 24f, slop, side = true)) // 竖着滚
        assertEquals(Verdict.OTHER, DrawerSwipe.decide(-30f, 0f, slop, side = false)) // 没有右侧边栏
        assertEquals(Verdict.OPEN, DrawerSwipe.decide(30f, 0f, slop, side = true)) // 往右照旧开左边的
    }
}
