package io.github.miyu_agent.litemiyu.ui.chat

import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.MotionDurationScale
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.coroutines.coroutineContext
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

// [Follower] 的走表那一半（文件超过 400 行拆出来的）：看人的手、每一帧把还没走完的走一截。

/** 走表、看人的手：页面在的时候一直挂着，没事做时睡着。 */
suspend fun Follower.drive() = coroutineScope {
    launch {
        state.interactionSource.interactions.collect {
            if (it is DragInteraction.Start) {
                // 人往上滚就算离开（`leave`）：不跟，停住的正文交给人；还没滑完的定在原处，换成真的滚动或者真的空白
                follow = false
                pinKey = null
                forgetPushed()
                dragFrom = state.firstVisibleItemIndex to state.firstVisibleItemScrollOffset
                bridge += glide
                if (glide > 0) scrollAsk += glide else padGoal += (-glide).roundToInt()
                glide = 0f
                vel = 0f
                release = null
                releaseAt = -1L
                fold = null
                write()
                wake.trySend(Unit)
            }
        }
    }
    launch {
        snapshotFlow { state.isScrollInProgress }.collect { scrolling ->
            if (scrolling) return@collect
            val from = dragFrom
            dragFrom = null
            if (from == null) {
                // 不是人滚的（回到底部、跳转）：停下时照在不在底下定
                follow = atBottom()
                return@collect
            }
            // 人滚的：往底滚、到了底才接着跟（`followAfter`）；倒着排时 index、offset 变小是往底走
            val now = state.firstVisibleItemIndex to state.firstVisibleItemScrollOffset
            val down = now.first < from.first || (now.first == from.first && now.second < from.second)
            follow = Anchor.followAfter(follow, if (down) 2f else -2f, atBottom())
        }
    }
    while (true) {
        wake.receive()
        lastNanos = -1L
        while (busy()) {
            scale = coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f
            withFrameNanos { frame(it) }
        }
        MotionTrace.stop("follower")
    }
}

private fun Follower.frame(t: Long) {
    // 一帧最多当两帧走（docs/02 第十一节第 2 条）：卡了一下（一轮结束时几样同时开始、新的一轮的内容同时排版，模拟器上量到 183 毫秒一帧）
    // 以后还没滑上来的接着慢慢滑，不一帧补完卡掉的那一截（h77、h79 量到一轮结束时一帧往上 48～158 像素，都是卡了一帧以后弹簧一步走完的）
    val dt = if (lastNanos < 0) 16f else ((t - lastNanos) / 1_000_000f).coerceAtMost(MAX_STEP_MS)
    lastNanos = t
    MotionTrace.start("follower", "列表的位置")
    // 补位没有对应的变化在路上（空白、滚动都换过去了还剩下的）：跟着的慢慢走掉，钉着的换成真的滚动。不留着一直不动的补位
    // 滚的那一下里内容自己变了、还没交给对账的（[carryTop]）不算没主的
    if (scrollAsk == 0f && padGoal == pad && expectHidden == 0f && expectShown == 0f && carryTop == 0f && carryLow == 0f && abs(bridge) >= 0.5f && !state.isScrollInProgress) {
        if (follow) {
            glide += bridge
            bridge = 0f
        } else {
            scrollAsk = bridge
        }
    }
    // 补位换成真的：滚动（钉着的、停住的）、空白变高变矮
    if (scrollAsk != 0f) {
        val want = scrollAsk
        scrollAsk = 0f
        // 倒着排：正的是让内容往下走（离开底）
        // dispatchRawDelta 当场重排（forceRemeasure），对账在它里面就跑了：那一次挪的全算自己让它挪的（[dispatching]）
        dispatching = true
        remeasured = false
        dispTop = 0f
        dispLow = 0f
        val used = state.dispatchRawDelta(want)
        dispatching = false
        if (!remeasured) {
            // 列表没当场重排（滚得少、看得见的几行够用时 LazyList 只挪各行的位置，不叫排版），这一帧画出来的已经是滚过的，补位却要等
            // 下一次对账才减掉：一帧里内容多挪了这一截，看着往回跳一下（h55/h56 量到 LONG 里一帧 12～24 像素的回头，前后都是
            // `S … now=false`）。让列表这一帧再对一次账（读 [nudge] 的是排版那一步），补位和滚动在同一帧换过去
            expectHidden -= used
            if (abs(used) >= 0.5f) nudge.intValue++
        } else {
            // 滚出来的是 -used（倒着排：往前滚内容往下走）；量到的多出来的那一截交给下一次对账（[measured]）
            carryTop += dispTop + used
            carryLow += dispLow + used
            if (abs(carryTop) >= 0.5f || abs(carryLow) >= 0.5f) nudge.intValue++ else {
                carryTop = 0f
                carryLow = 0f
            }
        }
        MotionTrace.frame { "S want=${want.roundToInt()} used=${used.roundToInt()} now=$remeasured" }
        // 滚不动的那一截（到头了）：慢慢走过去
        val left = want - used
        if (left < -0.5f && motion && System.nanoTime() < pinUntil && !state.canScrollBackward) {
            // 点开、收起钉着的时候已经到了底、滚不下去（收起以后内容不满一屏、或者本来就在底上）：底下垫上，被点的那一行不动（网页 hold 时
            // spacer 照 `padFor` 垫；三十步的一段收起时滚不动的那一截原来被慢慢滑走，被点的那一行往下漂，h56 量到 682、h62 量到 220 像素）。收完照常
            padGoal += (-left).roundToInt()
        } else if (abs(left) >= 0.5f && motion) {
            glide += left
            bridge -= left
        }
    }
    if (padGoal < 0) padGoal = 0
    if (padGoal != pad) {
        expectHidden += (padGoal - pad).toFloat()
        pad = padGoal
    }
    // 收垫着的空白：看得出来的往下滑（miyu-web `release`：先快后慢，三次方）
    if (releaseAt in 0..t && follow) {
        if (release == null) release = Follower.Release(pad, t)
        releaseAt = -1L
    }
    release?.let { r ->
        if (!follow) {
            release = null
        } else {
            val k = if (scale <= 0f || !motion) 1f else ((t - r.start) / 1_000_000f / (Follower.RELEASE_MS * scale)).coerceIn(0f, 1f)
            val next = min(pad, max(basePad, (r.from * (1 - k) * (1 - k) * (1 - k)).roundToInt()))
            if (next != pad) {
                expectShown += (next - pad).toFloat()
                pad = next
                padGoal = next
            }
            if (k >= 1f || pad <= basePad) {
                release = null
                // 垫的收完了：输入区上面那一叠吃掉的那一份不再垫回
                forgetPushed()
            }
        }
    }
    if (padPx.intValue != pad) padPx.intValue = pad
    // 键盘在动：还没滑完的在排版那一步照键盘的进度缩（[measured]），这里不走
    val grew = growing
    growing = false
    // 输入框上面那一叠里还有在收的（[DockMotion]）也算视口要变高：撤回排着的话时输入框多出来的那一行藏着的，等那一条收的时候露出来，
    // 不在它开始收以前的那一两帧自己滑上去（帮手八十二：动画系数 1 时连着撤三条，藏着的 104 像素先滑上去、再跟着收落回）
    if ((ime?.left() ?: 0) > 0 || grew || DockMotion.shrinking() > 0 || fold?.let { System.nanoTime() < it.end } == true) {
        // 键盘在动、视口在变高、一段在收：还没滑的先不走（键盘弹出的照键盘的进度缩；视口变高的由多出来的露出来，不往上推，变完了
        // 还藏着的才滑上来：放不放得下照变完以后的视口判；收着的收完再走）
        vel = 0f
    } else if (glide != 0f || vel != 0f) {
        val at = Spring.step(glide, vel, 0f, dt, if (scale <= 0f || !motion) 0f else Follower.GLIDE_TAU_MS * scale)
        MotionTrace.frame { "SP ${glide.roundToInt()}->${at.pos.roundToInt()} ime=${ime?.shown()}" }
        glide = at.pos
        vel = at.vel
    }
    write()
}

/** 跟随器自己的弹簧一帧最多走这么多毫秒（两帧）。 */
private const val MAX_STEP_MS = 33.4f
