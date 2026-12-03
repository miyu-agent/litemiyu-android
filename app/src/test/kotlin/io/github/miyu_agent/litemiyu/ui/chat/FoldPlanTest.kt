package io.github.miyu_agent.litemiyu.ui.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 一段收起时上面的内容往下走多少（[FoldPlan]，照 miyu-web `folding`：一开始算好终点，同时开始、同样长、同一条曲线）。 */
class FoldPlanTest {
    private val ms = 1_000_000L

    /** 照收起的动画一帧一帧走：每一帧底下多垫了收掉的那一截、减去往下走的；交回每一帧走的。 */
    private fun run(plan: FoldPlan, gone: Float, pad0: Float, view: Int, frames: Int = 24): List<Float> {
        var pad = pad0
        var collapsed = 0f
        val steps = ArrayList<Float>()
        for (i in 1..frames) {
            val now = plan.start + (plan.end - plan.start) * i / (frames + 1)
            val k = (now - plan.start).toFloat() / (plan.end - plan.start)
            val c = gone * Tl.Ease.transform(k)
            val ext = -(c - collapsed)
            collapsed = c
            pad -= ext
            val s = plan.step(now, pad, view, ext, Follower.KEEP) ?: break
            plan.done += s
            pad -= s
            steps += s
        }
        return steps
    }

    @Test
    fun movesOnlyWhatThePadCannotHoldAlongTheCurve() {
        val view = 2000
        // 还能垫 0.6 × 2000 = 1200，收掉 3000：上面的内容要往下走 1800
        val plan = FoldPlan(0, 380 * ms, 3000f, 0f)
        val steps = run(plan, 3000f, 0f, view)
        assertEquals(1800f, plan.move, 0.5f)
        assertTrue("一直往下（不回头）", steps.all { it >= 0f })
        // 从第一帧起就在走（不先垫满再追），走的快慢照同一条曲线：前一半走的比一半多（缓出）
        assertTrue(steps.first() > 0f)
        val half = steps.take(steps.size / 2).sum()
        assertTrue(half > plan.done / 2)
        assertTrue(plan.done > 1700f)
    }

    @Test
    fun aSmallFoldOnlyPads() {
        val plan = FoldPlan(0, 380 * ms, 300f, 0f)
        val steps = run(plan, 300f, 0f, 2000)
        assertEquals(0f, plan.move, 0f)
        assertTrue(steps.all { it == 0f })
    }

    @Test
    fun hiddenContentBelowGivesMoreRoom() {
        // 最新的内容还有 800 藏在视口下面（还没滑上来）：先露出它，再垫
        val plan = FoldPlan(0, 380 * ms, 3000f, 0f)
        plan.step(10 * ms, -800f, 2000, 0f, Follower.KEEP)
        assertEquals(1000f, plan.move, 0.5f)
    }

    @Test
    fun neverMovesMoreThanThePadAndCarriesTheRest() {
        val plan = FoldPlan(0, 380 * ms, 5000f, 200f)
        val s = plan.step(300 * ms, 50f, 2000, -10f, Follower.KEEP)!!
        assertTrue(s <= 50f)
        assertEquals(5000f - 10f - 1200f + 200f + 50f, plan.move, 0.5f)
        plan.done += s
        assertEquals(plan.move - s, plan.left(), 0.01f)
        assertNull(plan.step(400 * ms, 50f, 2000, 0f, Follower.KEEP))
    }
}
