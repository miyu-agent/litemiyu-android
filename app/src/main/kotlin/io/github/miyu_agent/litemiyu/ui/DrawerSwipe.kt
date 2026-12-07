package io.github.miyu_agent.litemiyu.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import io.github.miyu_agent.litemiyu.ui.side.SideMaxWidth
import io.github.miyu_agent.litemiyu.ui.side.SideState
import io.github.miyu_agent.litemiyu.ui.side.SwipeVelocity
import kotlin.math.abs

/**
 * 在对话区里向右滑打开会话列表（主流的手机 AI 应用都是这样；不做成「从左边缘滑」：手势导航时左边缘向右滑是系统的「返回」）。
 *
 * 抽屉自己的拖动（[androidx.compose.material3.ModalNavigationDrawer] 的 `gesturesEnabled`）跟着手指走、松手时照速度和位置
 * 决定开还是收回去；它只看横向走了多远。这里在它下面加一道门槛（[decide]）：
 * - 手指先竖着走的、斜得厉害的（离水平超过 [MAX_ANGLE_DEG] 度）、往左的、两根手指的，不给抽屉（把这一下的移动标成已用）；
 * - 里面能横向滚动的东西（代码块、表格）先认出横向滑动、自己用掉了的，抽屉同样拿不到（它们在里层，先收到）。
 *
 * 往左滑开右侧边栏（docs/02 第十八节）是同一套规矩的镜像：横向先走到、往左、离水平不超过 [MAX_ANGLE_DEG] 度、一根手指、里层没用掉的是
 * [Verdict.SIDE]。从右边缘往左滑在手势导航下同样是系统的「返回」，系统先拿走，到不了这里。
 *
 * 里层滚到头了、手指还在往同一个方向拖：剩下的由嵌套滚动交上来（[SwipeHandoff]），往左的交给右侧边栏、往右的松手时定开不开会话列表。
 */
object DrawerSwipe {
    enum class Verdict { UNDECIDED, OPEN, SIDE, OTHER }

    /** 离水平最多斜多少度还算「向右滑」。 */
    const val MAX_ANGLE_DEG = 30.0

    /** tan(30°) 的倒数：横向要至少是竖向的这么多倍。 */
    private val RATIO = 1.0 / kotlin.math.tan(Math.toRadians(MAX_ANGLE_DEG))

    /**
     * 从按下到现在一共走了 [dx]、[dy]（像素，向右、向下为正），[slop] 是系统的起滑距离。两个方向都没走到 [slop] 时还看不出来；
     * 横向先走到、往右、斜得不厉害的是 [Verdict.OPEN]；[side] 时往左的同样是 [Verdict.SIDE]；别的是 [Verdict.OTHER]。
     */
    fun decide(dx: Float, dy: Float, slop: Float, side: Boolean = false): Verdict = when {
        abs(dx) < slop && abs(dy) < slop -> Verdict.UNDECIDED
        dx >= slop && dx >= RATIO * abs(dy) -> Verdict.OPEN
        side && -dx >= slop && -dx >= RATIO * abs(dy) -> Verdict.SIDE
        else -> Verdict.OTHER
    }
}

/**
 * 给抽屉的拖动加门槛（[DrawerSwipe.decide]）。放在抽屉里面、对话页外面：同一下移动，里层（列表、代码块）先收到，这里其次，
 * 抽屉最后（都在 Main 这一轮）。判成 [DrawerSwipe.Verdict.OTHER] 以后这一下手势的移动都标成已用，抽屉的拖动就不开始；
 * 竖着滚的列表在里层、早已收到，不受影响。[enabled] 为假（抽屉、右侧边栏开着，不在对话页）时什么都不做。
 *
 * 给了 [side] 的，往左滑判成 [DrawerSwipe.Verdict.SIDE]：这一下的移动同样标成已用（左边的抽屉不动），由这里带着右侧边栏跟着手指走，
 * 松手时照速度和位置开或收（[SideState.release]，同抽屉的门槛）。
 *
 * 给了 [handoff] 的，这一层同时挂着它的嵌套滚动：里层（代码块、表格）滚到头剩下的交给侧边栏、会话列表；按下、松手由这里告诉它。
 */
internal fun Modifier.drawerSwipeGate(enabled: Boolean, side: SideState? = null, handoff: SwipeHandoff? = null): Modifier = if (!enabled) this else (if (handoff != null) nestedScroll(handoff) else this).pointerInput(side, handoff) {
    val slop = viewConfiguration.touchSlop
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        // 宽同侧边栏（屏幕和 360dp 取小的）：侧边栏还没画出来时第一下就能照它算几成
        val width = minOf(size.width.toFloat(), SideMaxWidth.toPx())
        handoff?.start(slop, width, SwipeVelocity.toPx())
        var dx = 0f
        var dy = 0f
        var verdict = DrawerSwipe.Verdict.UNDECIDED
        val velocity = VelocityTracker()
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Main)
            val change = event.changes.firstOrNull { it.id == down.id }
            if (change == null || !change.pressed) {
                // 抬起那一下不记进速度，同原来（帮手一百三十一试过连抬起一起记，600 像素 250 毫秒的快划就开不了侧边栏了）
                val v = velocity.calculateVelocity().x
                if (verdict == DrawerSwipe.Verdict.SIDE) side?.release(-v) else handoff?.finish(v)
                break
            }
            velocity.addPosition(change.uptimeMillis, change.position)
            if (verdict == DrawerSwipe.Verdict.UNDECIDED) {
                verdict = when {
                    // 里层已经用掉了（横向滚动的代码块、表格，竖着滚的列表）：归它。
                    change.isConsumed -> DrawerSwipe.Verdict.OTHER
                    event.changes.count { it.pressed } > 1 -> DrawerSwipe.Verdict.OTHER
                    else -> {
                        dx += change.position.x - change.previousPosition.x
                        dy += change.position.y - change.previousPosition.y
                        DrawerSwipe.decide(dx, dy, slop, side != null)
                    }
                }
                if (verdict == DrawerSwipe.Verdict.SIDE && side != null) {
                    side.widthPx = width
                    change.consume()
                    continue
                }
            }
            when (verdict) {
                DrawerSwipe.Verdict.OTHER -> change.consume()
                DrawerSwipe.Verdict.SIDE -> {
                    side?.dragBy(-(change.position.x - change.previousPosition.x))
                    change.consume()
                }
                DrawerSwipe.Verdict.OPEN -> break
                DrawerSwipe.Verdict.UNDECIDED -> Unit
            }
        }
    }
}
