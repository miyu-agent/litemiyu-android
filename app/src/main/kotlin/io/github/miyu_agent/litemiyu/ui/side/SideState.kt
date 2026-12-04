package io.github.miyu_agent.litemiyu.ui.side

import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** 右侧边栏的几段，照终端侧边栏的先后（`lm2-ui/src/ui/sidebar/parts.rs` 的 `all`）。 */
enum class SideSection { SESSION, WORKSPACE, CONTEXT, USAGE, JUMPS, FILES, RECENT }

/**
 * 右侧边栏开到哪（docs/02 第十八节）：外面只用三个入口——[open]（开，给了段落的滚到那一段）、[close]（收）、[snapClosed]（不要过渡，
 * 换页时）。[fraction] 0 是收着、1 是全开，手指拖着时跟着手指（[dragBy]、[release]，对话页上的门槛 `drawerSwipeGate` 和侧边栏自己的
 * 拖动都走这里）。开合的过渡和门槛照左边的抽屉（M3 `ModalNavigationDrawer`：`MotionScheme.defaultSpatialSpec`，松手时速度过
 * 400dp/s 照方向，不然过一半算开），由 [rememberSideState] 从主题里取。收着、不在动时 [shown] 是假：侧边栏一个节点都不组合。
 */
@Stable
class SideState internal constructor(private val scope: CoroutineScope) {
    /** 开了几成（0～1）：只在画的阶段读（位移、遮罩），开合时不重组。 */
    var fraction by mutableFloatStateOf(0f)
        private set

    /** 开着，或者正往开的方向走（返回键、门槛照它）。 */
    var target by mutableStateOf(false)
        private set

    /** 手指正拖着。 */
    private var dragging by mutableStateOf(false)

    /** 要滚到的那一段（加号菜单里的「跳转消息」「文件修改」）；收起以后清掉。[focusTick] 每开一次加一，同一段再开一次也滚。 */
    var focus by mutableStateOf<SideSection?>(null)
        private set
    var focusTick by mutableIntStateOf(0)
        private set

    /** 侧边栏要画：开着、在开合、在拖。 */
    val shown: Boolean by derivedStateOf { target || dragging || fraction > 0f }

    internal var spec: AnimationSpec<Float> = spring()
    internal var widthPx: Float = 1f
    internal var velocityPx: Float = 1f
    private var job: Job? = null

    /** 开；[section] 不是 null 的滚到那一段。 */
    fun open(section: SideSection? = null) {
        focus = section
        focusTick++
        animateTo(true)
    }

    fun close() = animateTo(false)

    /** 直接收起（换到别的页面时），没有过渡。 */
    fun snapClosed() {
        job?.cancel()
        dragging = false
        target = false
        fraction = 0f
        focus = null
    }

    /** 手指拖了 [px] 像素（往开的方向为正）。 */
    internal fun dragBy(px: Float) {
        if (!dragging) {
            job?.cancel()
            dragging = true
        }
        fraction = (fraction + px / widthPx.coerceAtLeast(1f)).coerceIn(0f, 1f)
    }

    /** 松手，[velocity] 是像素每秒（往开的方向为正）：照 [SideSwipe.settle] 开或收。 */
    internal fun release(velocity: Float) {
        dragging = false
        animateTo(SideSwipe.settle(fraction, velocity, velocityPx))
    }

    private fun animateTo(open: Boolean) {
        job?.cancel()
        target = open
        if (fraction == (if (open) 1f else 0f)) {
            if (!open) focus = null
            return
        }
        job = scope.launch {
            animate(fraction, if (open) 1f else 0f, animationSpec = spec) { v, _ -> fraction = v }
            if (!open) focus = null
        }
    }
}

/** 松手时开还是收（纯函数，照 M3 抽屉的门槛：速度过 [threshold] 照方向，不然过一半算开）。 */
object SideSwipe {
    fun settle(fraction: Float, velocity: Float, threshold: Float): Boolean = when {
        velocity > threshold -> true
        velocity < -threshold -> false
        else -> fraction >= 0.5f
    }
}

/** 侧边栏宽多宽：同左边的抽屉（`ModalDrawerSheet` 最宽 360dp，屏幕窄的照屏幕）。 */
internal val SideMaxWidth = 360.dp

/** 开合的过渡、速度门槛从主题里取（同左边的抽屉）。 */
@Composable
fun rememberSideState(): SideState {
    val scope = rememberCoroutineScope()
    val side = remember(scope) { SideState(scope) }
    side.spec = MaterialTheme.motionScheme.defaultSpatialSpec()
    side.velocityPx = with(LocalDensity.current) { 400.dp.toPx() }
    return side
}

/** 页面上拿右侧边栏的地方（App 给；预览、测试里没有的是 null，入口不画）。 */
val LocalSide = staticCompositionLocalOf<SideState?> { null }
