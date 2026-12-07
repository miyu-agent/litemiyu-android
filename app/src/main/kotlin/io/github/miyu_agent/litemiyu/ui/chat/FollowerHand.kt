package io.github.miyu_agent.litemiyu.ui.chat

import androidx.compose.foundation.lazy.LazyListLayoutInfo
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.unit.Velocity
import kotlin.math.roundToInt

// [Follower] 看人的手（文件超过 400 行拆出来的）：人一拖就离开、手势结束照 followAfter 定跟不跟；列表里面能自己滚的那几块交给列表的也算人的。

/**
 * 挂在列表外面的嵌套滚动（[Follower.modifier]）：列表自己的拖、甩，和里面一块能自己滚的东西（一步的详情里命令的输出、读文件的结果、
 * 差异卡片）滚到头交给列表的，都经过这里（[Hand]）。只看，不吃。
 */
internal class HandScroll(private val f: Follower) : NestedScrollConnection {
    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
        // 只认竖着的：正文里横着滚的代码块、表格（horizontalScroll）也经过这里，横着拖它们不是在滚列表，不能因此不跟
        if (available.y == 0f) return Offset.Zero
        val now = System.nanoTime()
        if (source == NestedScrollSource.UserInput) {
            if (f.hand.drag(now, available.y)) {
                MotionTrace.frame { "HAND on list=${f.state.isScrollInProgress}" }
                f.leave()
            }
        } else {
            f.hand.coast(now, available.y)
        }
        return Offset.Zero
    }

    /**
     * 人滚完一下（列表自己的、里面那一块交给列表的，手指的、惯性的都算）：照列表现在的样子重记「上一帧每一行在哪」（[resync]）。
     * 展开的那一行比视口还高时，列表滚的时候可见的行没变就不重排、只挪位置，[Follower.measured] 不跑，记的还是拖以前的；之后正文
     * 来了新的一块触发重排，拿旧的一比，人拖的整段被当成「内容自己挪了」钉回去（帮手一百二十二：拖到第 3 点，4 秒后回到第 1 点）。
     */
    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        if (consumed.y != 0f && f.hand.on) f.resync()
        return Offset.Zero
    }

    override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
        if (f.hand.lift()) {
            MotionTrace.frame { "HAND off list=${f.state.isScrollInProgress}" }
            // 列表自己还在甩的（少见：里面那块的惯性交给列表以后列表接着甩）等它停下，由 [drive] 里看 isScrollInProgress 的那一处收
            if (!f.state.isScrollInProgress) f.handOff()
        }
        return Velocity.Zero
    }
}

/**
 * 人的手在不在滚列表（[Hand]）：列表自己在拖、在甩，或者里面一块交给列表的手势还没结束。这时任何钉、补位都不和它抢
 * （docs/02 第十一节第 4 条）。
 */
internal fun Follower.touching(): Boolean = hand.busy(System.nanoTime(), state.isScrollInProgress)

/**
 * 人一拖（网页 `leave`）：不跟，停住的正文交给人；还没滑完的定在原处，换成真的滚动或者真的空白；点开、收起时的钉放开（网页 `leave` 清
 * `hold`：钉着的时候人拖了，人赢）。一次手势只做一次（[dragFrom] 记着这一次手势还没收，手势结束 [handOff] 只收一次）。
 */
internal fun Follower.leave() {
    follow = false
    pinKey = null
    pinUntil = 0L
    // 过渡还在走也放开：不清的话下一次对账 [pinHeld] 照「过渡还在走」又把钉续上（[PinHold]，最多 3 秒乘动画时长系数），人拖的被钉回
    pinMoving = null
    pinning = false
    forgetPushed()
    if (dragFrom == null) dragFrom = state.firstVisibleItemIndex to state.firstVisibleItemScrollOffset
    bridge += glide
    if (glide > 0) scrollAsk += glide else padGoal += (-glide).roundToInt()
    glide = 0f
    vel = 0f
    release = null
    releaseAt = -1L
    write()
    wake.trySend(Unit)
}

/**
 * 人的手势结束了：往底滚、到了底才接着跟（`followAfter`，往哪走照 [Hand.towardBottom]）。一次手势只算一次。
 */
internal fun Follower.handOff() {
    // 人停在哪就从哪记（列表滚的最后几下可能没重排，[HandScroll.onPostScroll]）
    resync()
    val from = dragFrom ?: return
    dragFrom = null
    val down = Hand.towardBottom(hand.dy)
    follow = Anchor.followAfter(follow, if (down) 2f else -2f, atBottom())
    MotionTrace.frame { "HAND done down=$down dy=${hand.dy.roundToInt()} idx=${from.first}/${from.second}->${state.firstVisibleItemIndex}/${state.firstVisibleItemScrollOffset} follow=$follow" }
}

/**
 * 照列表现在的样子（[androidx.compose.foundation.lazy.LazyListState.layoutInfo]，滚了没重排也是新的）重记每一行的上沿：下一次对账从这里比。
 * 自己刚滚了、还没对过账的那一截（[Follower.unseen]，下一次对账照 expectHidden 扣）不算进来，不然它被扣两遍。
 */
internal fun Follower.resync(info: LazyListLayoutInfo = state.layoutInfo) {
    lastEdges.clear()
    for (it in info.visibleItemsInfo) lastEdges[it.key] = it.edge() - unseen
    // 最上面看得见的那一行也照人滚到的记（转屏、改字体时照它放回去，第十一节第 21 条）。[placed] 原来管这件事，可是这里先把参照记成了
    // 滚过的，它看到「没挪」就不记了：人甩的最后几帧没重排时 [noteTop] 停在甩到一半，往上翻着转屏又会丢位置（MS-4 修的那一处）
    if (lastView > 0) noteTop(info.visibleItemsInfo, lastView)
}
