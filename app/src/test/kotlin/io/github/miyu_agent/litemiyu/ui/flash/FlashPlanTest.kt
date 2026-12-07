package io.github.miyu_agent.litemiyu.ui.flash

import io.github.miyu_agent.litemiyu.ui.flash.FlashPlan.Arrive
import io.github.miyu_agent.litemiyu.ui.flash.FlashPlan.Release
import org.junit.Assert.assertEquals
import org.junit.Test

/** 顶上那一条提示的几样判断（docs/02 第四节「提示」）。 */
class FlashPlanTest {
    @Test
    fun shortAndLongMatchTheSystemToast() {
        assertEquals(2000, FlashPlan.durationMs(long = false))
        assertEquals(3500, FlashPlan.durationMs(long = true))
    }

    @Test
    fun accessibilityTimeoutOnlyMakesItLonger() {
        // 系统「操作的时长」设了 10 秒：照它停
        assertEquals(10_000, FlashPlan.durationMs(long = false) { 10_000 })
        // 给了比原来短的（不该有，防着）：照原来的
        assertEquals(3500, FlashPlan.durationMs(long = true) { 100 })
    }

    @Test
    fun sameTextWhileShowingOnlyExtends() {
        assertEquals(Arrive.EXTEND, FlashPlan.arrive("已复制 12 个字 ✂️", leaving = false, text = "已复制 12 个字 ✂️"))
    }

    @Test
    fun otherTextOrLeavingReplaces() {
        assertEquals(Arrive.REPLACE, FlashPlan.arrive(null, leaving = false, text = "没有这个命令"))
        assertEquals(Arrive.REPLACE, FlashPlan.arrive("已复制", leaving = false, text = "已切换并设为默认：无功能 🙂"))
        // 同一句正在收：重新出来（不然点了的人看不到这一次）
        assertEquals(Arrive.REPLACE, FlashPlan.arrive("没有这个命令", leaving = true, text = "没有这个命令"))
    }

    @Test
    fun extendNeverShortens() {
        // 还剩 3 秒的长提示，又来一句同样的短的：照晚的那个
        assertEquals(4000L, FlashPlan.extendUntil(until = 4000, now = 1000, durationMs = 2000))
        assertEquals(5000L, FlashPlan.extendUntil(until = 2000, now = 3000, durationMs = 2000))
    }

    @Test
    fun releaseTapSwipeOrBack() {
        val h = 100
        val slop = 20
        val fling = 150f
        assertEquals(Release.TAP, FlashPlan.release(dy = 3f, velocity = 10f, height = h, slop = slop, flingVelocity = fling))
        // 往上划过一半的高
        assertEquals(Release.AWAY, FlashPlan.release(dy = -60f, velocity = 0f, height = h, slop = slop, flingVelocity = fling))
        // 往上甩，距离不够、够快
        assertEquals(Release.AWAY, FlashPlan.release(dy = -25f, velocity = -800f, height = h, slop = slop, flingVelocity = fling))
        // 拖了一点又放下
        assertEquals(Release.BACK, FlashPlan.release(dy = -30f, velocity = -20f, height = h, slop = slop, flingVelocity = fling))
        // 往下拖、往下甩：不收
        assertEquals(Release.BACK, FlashPlan.release(dy = 80f, velocity = 900f, height = h, slop = slop, flingVelocity = fling))
    }

    @Test
    fun dragFollowsUpOnlyAndFades() {
        assertEquals(0f, FlashPlan.dragOffset(40f))
        assertEquals(-40f, FlashPlan.dragOffset(-40f))
        assertEquals(1f, FlashPlan.dragAlpha(40f, 100))
        assertEquals(0.6f, FlashPlan.dragAlpha(-40f, 100), 1e-6f)
        assertEquals(0f, FlashPlan.dragAlpha(-300f, 100))
    }

    @Test
    fun topClearsBarsAndStaysInsideShortWindows() {
        // 竖屏：状态栏 63 + 顶栏 147 + 空 21
        assertEquals(231, FlashPlan.top(safeTop = 63, bar = 147, gap = 21, windowHeight = 2388, minHeight = 126))
        // 很矮的窗口（分屏的一半）：不出窗口
        assertEquals(74, FlashPlan.top(safeTop = 63, bar = 147, gap = 21, windowHeight = 200, minHeight = 126))
        assertEquals(0, FlashPlan.top(safeTop = 63, bar = 147, gap = 21, windowHeight = 100, minHeight = 126))
    }

    @Test
    fun widthKeepsMarginsAndCap() {
        // 竖屏 1080 宽、两边各 16dp（42px）
        assertEquals(996, FlashPlan.maxWidth(windowWidth = 1080, safeLeft = 0, safeRight = 0, margin = 42, cap = 1470))
        // 横屏、左边有刘海：让开刘海，再不超过上限
        assertEquals(1470, FlashPlan.maxWidth(windowWidth = 2388, safeLeft = 110, safeRight = 0, margin = 42, cap = 1470))
        assertEquals(0, FlashPlan.maxWidth(windowWidth = 50, safeLeft = 0, safeRight = 0, margin = 42, cap = 1470))
    }

    @Test
    fun linesTwoPerParagraph() {
        assertEquals(2, FlashPlan.maxLines("这段文字太长，已转成附件：很长很长的文件名-🙂.txt"))
        assertEquals(4, FlashPlan.maxLines("有 1 张图已经不在手机上了\n已撤回 · 已停止 2 个任务"))
        assertEquals(FlashPlan.MAX_LINES, FlashPlan.maxLines("a\nb\nc\nd\ne"))
    }
}
