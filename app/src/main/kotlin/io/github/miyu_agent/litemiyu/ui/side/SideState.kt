package io.github.miyu_agent.litemiyu.ui.side

import android.content.Context
import android.content.SharedPreferences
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** 右侧边栏里的卡（miyu-web 仪表盘 `packages/dashboard/` 自带的那几张里 LiteMiyu 有的两张：待办、展示文件核心没有，docs/02 第十八节）。 */
enum class SideCard { TASKS, FILES }

/**
 * 右侧边栏开到哪（docs/02 第十八节）：外面只用三个入口——[open]（开，给了卡的滚到那张卡）、[close]（收）、[snapClosed]（不要过渡，
 * 换页时）。[fraction] 0 是收着、1 是全开，手指拖着时跟着手指（[dragBy]、[release]，对话页上的门槛 `drawerSwipeGate` 和侧边栏自己的
 * 拖动都走这里）。开合的过渡和门槛照左边的抽屉（M3 `ModalNavigationDrawer`：`MotionScheme.defaultSpatialSpec`，松手时速度过
 * 400dp/s 照方向，不然过一半算开），由 [rememberSideState] 从主题里取。收着、不在动时 [shown] 是假：侧边栏一个节点都不组合。
 */
@Stable
class SideState internal constructor(private val scope: CoroutineScope, private val prefs: SharedPreferences? = null) {
    /** 开了几成（0～1）：只在画的阶段读（位移、遮罩），开合时不重组。 */
    var fraction by mutableFloatStateOf(0f)
        private set

    /** 开着，或者正往开的方向走（返回键、门槛照它）。 */
    var target by mutableStateOf(false)
        private set

    /** 手指正拖着。 */
    private var dragging by mutableStateOf(false)

    /**
     * 要滚到的那张卡（加号菜单里的「文件修改」、用量那一行右端的后台任务入口）；收起以后清掉。[focusTick] 每开一次加一，同一张再开一次也滚。
     */
    var focus by mutableStateOf<SideCard?>(null)
        private set
    var focusTick by mutableIntStateOf(0)
        private set

    /** 侧边栏要画：开着、在开合、在拖。 */
    val shown: Boolean by derivedStateOf { target || dragging || fraction > 0f }

    internal var spec: AnimationSpec<Float> = spring()
    internal var widthPx: Float = 1f
    internal var velocityPx: Float = 1f
    private var job: Job? = null

    /**
     * 卡里人展开、收起的（miyu-web 仪表盘「这个标签页里记着」：`collapsed`、`expanded`、`doneOpen`、`filesOpen`）：侧边栏收着时也留着，
     * 应用这一次运行里一直记着，不存盘。
     */
    var collapsed by mutableStateOf(emptySet<String>())
    var expanded by mutableStateOf(emptySet<String>())
    var doneOpen by mutableStateOf(false)
    var filesOpen by mutableStateOf(false)

    /**
     * 点过停止、还没停下的任务（「会话:编号」，那一行的停止键灰着），点了「全部停止」还没全停完的时刻（按钮写「停止中」、灰着，最多等
     * [STOP_WAIT_MS]，miyu-web `stopping`、`stoppingAll`）。侧边栏收着时也留着（停的请求还在路上）。
     */
    var stopping by mutableStateOf(emptySet<String>())
    var stoppingAllSince by mutableStateOf<Long?>(null)

    /** 收起了正文的卡（点卡的标题收起、展开，miyu-web W-1070）：记在这台手机上（应用自己的偏好，同 miyu-web 记在这台设备上）。 */
    var folded by mutableStateOf(prefs?.getStringSet(FOLDED, null).orEmpty().mapNotNull { n -> SideCard.entries.firstOrNull { it.name == n } }.toSet())
        private set

    fun fold(card: SideCard) {
        folded = if (card in folded) folded - card else folded + card
        prefs?.edit()?.putStringSet(FOLDED, folded.map { it.name }.toSet())?.apply()
    }

    /**
     * 从侧边栏点子代理切进去看它的对话时记下主会话（侧边栏先收起，盖在对话上看不见正文）：回到这个主会话时侧边栏照原样开回来（miyu-web 进子代理
     * 时这一栏一直留着，回来还是开着的）。切到别的会话就不开了。
     */
    var reopenFor: String? = null

    /** 开；[card] 不是 null 的滚到那张卡。 */
    fun open(card: SideCard? = null) {
        focus = card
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

/** 松手时照速度定开合的门槛：同 M3 抽屉（400dp 每秒）。 */
internal val SwipeVelocity = 400.dp

/** 侧边栏宽多宽：同左边的抽屉（`ModalDrawerSheet` 最宽 360dp，屏幕窄的照屏幕）。 */
internal val SideMaxWidth = 360.dp

/** 全部停止最多等多久就放开按钮（miyu-web `STOP_WAIT_MS`：一下子发很多个停止时核心有一部分很久不回）。 */
internal const val STOP_WAIT_MS = 15_000L

/** 收起了正文的卡记在应用自己的偏好「ui」里的这一项。 */
private const val FOLDED = "side_folded"

/** 开合的过渡、速度门槛从主题里取（同左边的抽屉）。 */
@Composable
fun rememberSideState(): SideState {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val side = remember(scope) { SideState(scope, context.getSharedPreferences("ui", Context.MODE_PRIVATE)) }
    side.spec = MaterialTheme.motionScheme.defaultSpatialSpec()
    side.velocityPx = with(LocalDensity.current) { SwipeVelocity.toPx() }
    return side
}

/** 页面上拿右侧边栏的地方（App 给；预览、测试里没有的是 null，入口不画）。 */
val LocalSide = staticCompositionLocalOf<SideState?> { null }
