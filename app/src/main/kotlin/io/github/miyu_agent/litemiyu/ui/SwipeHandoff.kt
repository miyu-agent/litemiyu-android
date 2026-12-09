package io.github.miyu_agent.litemiyu.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.unit.Velocity
import io.github.miyu_agent.litemiyu.ui.chat.MotionTrace
import io.github.miyu_agent.litemiyu.ui.side.SideState
import io.github.miyu_agent.litemiyu.ui.side.SideSwipe

/**
 * 对话页上横着拖，谁先拿（docs/02 第十八节「横着拖归谁」）：手指落在一块自己能横着滚的东西上（代码块、表格、附件那一排），先归它；
 * 它滚到头了、手指还在往同一个方向拖，剩下的才交给外面。这里是「交给外面」那一半的规矩（纯逻辑，单元测试照它测），
 * 接到 Compose 的嵌套滚动上的是 [SwipeHandoff]。
 *
 * - 往左（手指往左、里面滚到了最右边）：剩下的连着够 [slop] 就交给右侧边栏，侧边栏先拉出这一截剩下的（[handed]，连没到 [slop] 时攒着的那几下），
 *   之后这一下手势里横着的移动都给侧边栏（跟着手指走，往回拖就往回收），松手时照侧边栏自己的门槛开或收（[SideSwipe.settle]）。
 *   攒着的那一截要算进去：往右交给会话列表时松手看的是整段剩下的（[rest]），往左原来扔掉了攒到 [slop] 的那一截（二三十到五十像素），
 *   一下拖动开始时代码块已经在头上的，侧边栏拉出 0.48～0.49 就松手、合回去，什么都不发生，要再拖一两下才出来；往右同样的拖法第一下就开
 *   （帮手一百三十四在模拟器上照真机的拖法量的：600 像素、0.6 秒，松手的速度 1000 像素每秒，没到 400dp 每秒的门槛，开不开全看拉出几成）。
 * - 往右（里面滚到了最左边）：左边的会话列表是 M3 的抽屉，没有让外面带着它跟手指走的入口；剩下的往右的记着，松手时照同一个门槛
 *   （剩下的有没有过抽屉宽的一半、松手的速度）定开不开。
 * - 里面又吃了（往回拖、离开了头）：连着的那一截断了，从零再算。
 * - 交给外面的那一下松手以后的甩（惯性）不再给里面（[takeFling]）。
 * - 松手以后才到的那几下（里面的横滚是在协程里一下一下处理的，最后几下的剩余常常在门槛看见抬起以后才交上来）不算：一下手势只在
 *   按下到松手之间交接，不然松手以后又判成交给侧边栏，侧边栏停在半开、没人松手（帮手一百三十一在横屏上实测到一次：
 *   松手 6 毫秒以后又来了 -42 像素）。
 */
internal class Handoff {
    enum class Owner { NONE, SIDE }

    var owner = Owner.NONE
        private set

    /** 这一下手势里，里面滚到头以后剩下的、同一个方向连着的移动（像素，往右为正）。 */
    var rest = 0f
        private set

    /** 交给右侧边栏那一下，侧边栏一下拉出多少（像素，往开的方向为正）：到那一刻为止连着剩下的那一整截。 */
    var handed = 0f
        private set

    private var slop = 1f
    private var swallow = false
    private var ended = true

    /** 一下手势开始（手指按下）：[slop] 是系统的起滑距离。 */
    fun start(slop: Float) {
        this.slop = slop
        owner = Owner.NONE
        rest = 0f
        handed = 0f
        swallow = false
        ended = false
    }

    /**
     * 里面这一下吃了 [consumedX]、剩下 [dx]（像素，手指往右为正）。[hasSide] 有右侧边栏。交回 true：刚刚交给了右侧边栏。
     */
    fun leftover(consumedX: Float, dx: Float, hasSide: Boolean): Boolean {
        if (ended || owner != Owner.NONE) return false
        if (consumedX != 0f) rest = 0f
        if (dx == 0f) return false
        if (rest != 0f && (rest > 0f) != (dx > 0f)) rest = 0f
        rest += dx
        if (hasSide && rest <= -slop) {
            owner = Owner.SIDE
            handed = -rest
            return true
        }
        return false
    }

    enum class Finish { NOTHING, RELEASE_SIDE, OPEN_DRAWER }

    /**
     * 松手：[velocityX] 是手指松开时的横向速度（像素每秒，往右为正），[drawerWidth] 抽屉宽，[threshold] 照速度定开合的门槛（像素每秒）。
     * 交给了右侧边栏的照它的门槛松手（调用的一方 `side.release(-velocityX)`）；往右剩下的够 [slop]、过了抽屉的门槛的开会话列表。
     */
    fun finish(velocityX: Float, drawerWidth: Float, threshold: Float): Finish {
        val r = when {
            owner == Owner.SIDE -> Finish.RELEASE_SIDE
            rest >= slop && SideSwipe.settle(rest / drawerWidth.coerceAtLeast(1f), velocityX, threshold) -> Finish.OPEN_DRAWER
            else -> Finish.NOTHING
        }
        swallow = r != Finish.NOTHING
        owner = Owner.NONE
        rest = 0f
        ended = true
        return r
    }

    /** 松手以后那一下甩：交给了外面的，吃掉（交回 true），不再让里面接着滚。只吃一次。 */
    fun takeFling(): Boolean = swallow.also { swallow = false }
}

/**
 * [Handoff] 接到 Compose 的嵌套滚动上：挂在对话页门槛那一层（`drawerSwipeGate`）。里面横着滚的东西（`horizontalScroll`、
 * `scrollable`）每一下先问外面（[onPreScroll]：交给了右侧边栏的，横着的全给它），自己吃完剩下的再交上来（[onPostScroll]）。
 * 只看手指拖的（[NestedScrollSource.UserInput]）：里面自己甩到头剩下的不算。竖着的一概不碰（列表、跟随器照旧）。
 */
internal class SwipeHandoff(private val side: SideState?, private val openDrawer: () -> Unit) : NestedScrollConnection {
    val logic = Handoff()

    /** 侧边栏宽（[SideState.widthPx]、抽屉宽同它）、开合的速度门槛：门槛那一层按下时给。 */
    var widthPx = 1f
    var thresholdPx = 1f

    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
        if (source != NestedScrollSource.UserInput || logic.owner != Handoff.Owner.SIDE || available.x == 0f) return Offset.Zero
        side?.dragBy(-available.x)
        return Offset(available.x, 0f)
    }

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        if (source != NestedScrollSource.UserInput) return Offset.Zero
        if (!logic.leftover(consumed.x, available.x, side != null)) return Offset.Zero
        MotionTrace.frame { "HANDOFF side rest=${logic.rest.toInt()}" }
        side?.widthPx = widthPx
        // 攒到交接为止的那一整截一起拉出来（[Handoff.handed]），同往右交给会话列表时算整段剩下的
        side?.dragBy(logic.handed)
        return Offset(available.x, 0f)
    }

    override suspend fun onPreFling(available: Velocity): Velocity =
        if (logic.takeFling()) Velocity(available.x, 0f) else Velocity.Zero

    /** 一下手势开始。 */
    fun start(slop: Float, width: Float, threshold: Float) {
        logic.start(slop)
        widthPx = width
        thresholdPx = threshold
    }

    /** 手指都抬起来了：[velocityX] 手指的横向速度（往右为正）。 */
    fun finish(velocityX: Float) {
        when (logic.finish(velocityX, widthPx, thresholdPx)) {
            Handoff.Finish.RELEASE_SIDE -> {
                MotionTrace.frame { "HANDOFF release v=${velocityX.toInt()}" }
                side?.release(-velocityX)
            }
            Handoff.Finish.OPEN_DRAWER -> {
                MotionTrace.frame { "HANDOFF drawer v=${velocityX.toInt()}" }
                openDrawer()
            }
            Handoff.Finish.NOTHING -> Unit
        }
    }
}
