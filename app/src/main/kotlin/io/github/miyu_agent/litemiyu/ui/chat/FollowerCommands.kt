package io.github.miyu_agent.litemiyu.ui.chat

import androidx.compose.foundation.gestures.scrollBy
import kotlin.math.max
import kotlin.math.roundToInt

// [Follower] 收到的指令（文件超过 400 行拆出来的）：发出了一句、开始下一步、清空、重做、点开收起、回到底部、跳转、切走切回。

/**
 * 发出了一句（[key] 是它那一行）：回到最底下跟着；垫的空白先给这句话填，剩下的收掉。重做、编辑记下了位置的（[keep]）：这一句落回那个位置
 * （排出来的那一帧就放好，[land]），垫着的留着，这一轮结束以后照常收（miyu-web `arrived`）。
 */
fun Follower.sent(key: Any) {
    follow = true
    pinKey = null
    // 发出去的那一会儿视口变高全垫：键盘收起、编辑那一条变成运行状态行、排着的那一条发出去时，你的那句话不先跟着往下、再被第一步推上来
    sentUntil = System.nanoTime() + ((Tl.FOLD_MS + 200) * scale).toLong() * 1_000_000L
    if (kept != null && System.nanoTime() - keptAt > KEEP_FOR_NS) kept = null
    if (kept == null) releaseAt = System.nanoTime() else arriving = key
    wake.trySend(Unit)
}

/**
 * 键盘要弹出来了（撤回排着的话、填了命令：字放回输入框，键盘弹出来接着打）：这时输入框上面那一叠往往已经开始收（撤回的那一条），键盘要过几帧才开始动。
 * 这几帧里那一叠让出来的、本该让正文跟着输入区落回去的那一截先垫着（[fallPad]），键盘弹出先吃它（不记账），收起时正文照常落回：正文不先往下、
 * 再被键盘顶上去（第十一节第 19 条「放不放得下照变完以后的视口判」）。键盘已经露着、在动的不用。
 */
fun Follower.keyboardComing() {
    if ((ime?.shown() ?: 0) > 0 || (ime?.left() ?: 0) > 0) return
    kbComingUntil = System.nanoTime() + ((Tl.FOLD_MS + 200) * scale).toLong() * 1_000_000L
    MotionTrace.frame { "KC coming" }
    wake.trySend(Unit)
}

/** 开始下一步了（思考、调工具）：停住着、人没滚过的，回到最底下接着跟。 */
fun Follower.stepped() {
    if (pinKey == null) return
    pinKey = null
    follow = true
    state.requestScrollToItem(0)
}

/** 底下多出新的一行：跟着的时候排到第 0 行（倒着排的列表照 key 认住原来那一行，不要求的话就不跟了）。 */
fun Follower.newBottom() {
    if (follow) state.requestScrollToItem(0)
}

/** 清空了上下文：那一行（[key]）顶到视口最上面，之后从它下面接着排。 */
fun Follower.toTop(key: Any) {
    baseKey = key
    baseFresh = true
    follow = true
    pinKey = null
}

/**
 * 重做、编辑以后发出去以前（miyu-web `follow.js` 的 `keep`）：记住 [key] 那一句在屏幕上的位置（上沿离视口上沿多远），撤掉的内容空出来的
 * 地方垫着、视口不退；重发的那一句来了落回同一个位置（[sent]、[land]）。那一句不在屏幕上的不记（照常回到最底下）。
 */
fun Follower.keep(key: Any) {
    val info = state.layoutInfo
    val row = info.visibleItemsInfo.firstOrNull { it.key == key }
    val view = info.viewportEndOffset - info.viewportStartOffset - extendPx
    arriving = null
    // 那一句在屏幕上（上沿在视口里）才记；滚到视口外面的（多排出来的那一截里）不记，发出去照常回到最底下
    kept = row?.let { view - (it.offset + it.size) + shown.floatValue }?.takeIf { it >= 0f && it < view }
    keptAt = System.nanoTime()
    if (kept == null) return
    follow = true
    pinKey = null
    MotionTrace.frame { "K keep key=$key top=${kept?.roundToInt()}" }
}

/** 重做、编辑记下了位置、还在等重发的那一句（[sent]）。 */
fun Follower.keeping(): Boolean = kept != null && arriving == null

/** 重做、编辑没发成。 */
fun Follower.forget() {
    kept = null
    arriving = null
}

/** 记下的位置多久不用就作废（撤回没成、核心没回）。 */
private const val KEEP_FOR_NS = 15_000_000_000L

/**
 * 点开、收起：被点的那一行钉在原地（[measured] 里照最上面那一行钉，跟着的先拿垫的空白），[ms] 毫秒（乘动画时长系数，和展开、收起的
 * 动画一样长）以后照在不在底下定跟不跟（网页 `toggled`）。[moving] 是展开、收起的过渡还没走完：它在走就一直钉、走完再钉一小会儿
 * （[PinHold]；机器忙时点完以后第一帧卡了很久，过渡比点的那一刻晚开始）。还没滑完的定在原处（同人拖了一下），不一下跳过去。
 */
fun Follower.pinFor(ms: Long, drop: Float = 0f, moving: (() -> Boolean)? = null) {
    val now = System.nanoTime()
    // 被点的那一行在视口上面多少：收起的那几帧先让它落到视口上沿（[PinLand]）
    pinDrop = drop
    pinUntil = now + (ms * scale).toLong() * 1_000_000L
    pinCap = pinUntil + (PIN_CAP_MS * scale).toLong() * 1_000_000L
    pinMoving = moving
    pinWasMoving = false
    MotionTrace.frame { "PIN ms=$ms scale=$scale drop=${drop.roundToInt()}" }
    pinning = true
    bridge += glide
    if (glide > 0) scrollAsk += glide else padGoal += (-glide).roundToInt()
    glide = 0f
    vel = 0f
    write()
    wake.trySend(Unit)
}

/** 这一次对账照不照点开、收起钉着算（[pinFor]、[PinHold]）：过渡还在走的把钉的时候往后挪。 */
internal fun Follower.pinHeld(now: Long): Boolean {
    val m = pinMoving
    if (m != null) {
        val moving = now < pinCap && m()
        val until = PinHold.until(now, pinUntil, pinCap, moving, pinWasMoving, (PIN_TAIL_MS * scale).toLong() * 1_000_000L)
        if (until != pinUntil) MotionTrace.frame { "PINX moving=$moving left=${(until - now) / 1_000_000}ms" }
        pinUntil = until
        pinWasMoving = moving
        if (now >= pinUntil) pinMoving = null
    }
    return now < pinUntil
}

/** 展开、收起的过渡走完以后再钉多久（毫秒，乘动画时长系数）。 */
private const val PIN_TAIL_MS = 200L

/** 过渡一直不走完（那一块离开了组合）时最多多钉多久（毫秒，乘动画时长系数）。 */
private const val PIN_CAP_MS = 3000L

/**
 * 最新的那一行的下沿在视口下沿以下多远（像素，不算底下垫的空白；miyu-web `chat.js` 的 `distanceToBottom`）。「回到底部」照它
 * 露不露（[MessageList]）。倒着排：offset 是从下沿量到这一行的下沿。最底下几行不在视口里时，照看得见的几行的平均高估它们。
 */
fun Follower.distanceToBottom(): Int {
    val info = state.layoutInfo
    val all = info.visibleItemsInfo
    // 垫空白的那一行看得见：内容都在视口下沿以上
    if (all.isEmpty() || all.any { it.key == Follower.PAD_KEY }) return 0
    val low = all.minBy { it.index }
    val below = (info.viewportStartOffset - low.offset).coerceAtLeast(0)
    return below + (low.index - 1).coerceAtLeast(0) * (all.sumOf { it.size } / all.size)
}

/** 「回到底部」。 */
suspend fun Follower.toBottom() {
    stopMotion()
    follow = true
    pinKey = null
    auto = true
    state.animateScrollToItem(0)
}

/** 跳到倒着数第 [index] 行，让它停在看得见的区域的最上面。 */
suspend fun Follower.jump(index: Int, key: Any? = null) {
    stopMotion()
    follow = false
    auto = true
    state.scrollToItem(index)
    val info = state.layoutInfo
    // 照 key 认（末尾那一行不在视口里时 index 差一行）
    val item = info.visibleItemsInfo.firstOrNull { if (key != null) it.key == key else it.index == index } ?: return
    // 照它现在真在哪算（倒着排：上沿离视口下沿 offset + size）：最上面那几行滚不到视口底下（到头了），原来照「排在最底下」算的那一截
    // 会把它推出视口、落到下面的长回答里（h48 点钉着的第一句话跳到了第二段回答中间）
    val view = info.viewportEndOffset - info.viewportStartOffset - extendPx
    val top = view - (item.offset + item.size) + shown.floatValue
    if (top > 0f) state.scrollBy(-top)
}

/**
 * 列表画出来了（这个会话第一次、切回来、从别的页面回来）：直接到位。这一轮已经结束了的，垫着的空白直接收掉（不在眼前放一段收起），
 * 一轮在不在跑记下来（[turn] 不把它当成「刚结束」）。
 */
fun Follower.attach(running: Boolean) {
    this.running = running
    if (!running) {
        pad = 0
        padGoal = 0
        padPx.intValue = 0
    }
}

/**
 * 列表不画了（换到别的会话、离开对话页）：没走完的直接走到头，对账的参照清掉（回来以后第一帧没有对比、直接到位）。跟着不跟、
 * 停住在哪一段、哪几段停过、垫着的空白、列表的位置都留着：这是这个会话自己的（[SessionView]）。
 */
fun Follower.detach() {
    // 不在跟的：记下最上面看得见的那一行离视口上沿多远（[measured] 回来的第一帧照它放）
    val top = state.layoutInfo.visibleItemsInfo.maxByOrNull { it.index }
    keepTop = if (!follow && top != null && lastView > 0) top.key to (lastView - top.edge() + shown.floatValue) else null
    keepIndex = if (keepTop != null) top?.index ?: -1 else -1
    stopMotion()
    if (padGoal < 0) padGoal = 0
    pad = padGoal
    padPx.intValue = pad
    expectHidden = 0f
    expectShown = 0f
    carryTop = 0f
    carryLow = 0f
    lastEdges.clear()
    lastView = 0
    imeLeft = 0
    imeViewSeen = true
    imeClosing = false
    ime = null
    pinUntil = 0L
    pinMoving = null
    dragFrom = null
    // 手势中途离开（里面那一块不在了，收不到惯性走完）：这一次手势作废
    hand.lift()
}

/** 量的时候记的一段（[MotionTrace]）。 */
fun Follower.describe(): String = "y=${shown.floatValue.roundToInt()} glide=${glide.roundToInt()} bridge=${bridge.roundToInt()} pad=$pad follow=$follow pin=${pinKey != null}"

internal fun Follower.stopMotion() {
    forgetPushed()
    glide = 0f
    vel = 0f
    bridge = 0f
    scrollAsk = 0f
    release = null
    releaseAt = -1L
    write()
}

/** 忘掉输入区上面那一叠、键盘吃掉的空白（[Follower.ateKb]）：人滚了、换了会话、回到底部、停住在长回答上以后不再垫回。 */
internal fun Follower.forgetPushed() {
    ateKb = 0
    ateDock = 0
    growPad = 0
    hiddenKb = 0
    fallPad = 0
    DockMotion.ledger.forgetAte()
}

/** 正文末尾、消息底下多出来的一行（三个球、压缩的进度、撤回以后那一行）的 key：最多同时有一行。 */
internal val TAIL_ROWS = setOf("waiting", "compacting", "undone")

/** 跳到 [key] 那一条（[items] 是会话的消息）：倒着排，第 0 行是垫空白的那一行，三个点那一行在的时候再多一行。 */
suspend fun Follower.jumpTo(items: List<io.github.miyu_agent.litemiyu.engine.ChatItem>, key: String) {
    val at = items.indexOfFirst { it.key == key }
    if (at < 0) return
    jump(items.size - at + (if (state.layoutInfo.visibleItemsInfo.any { it.key in TAIL_ROWS }) 1 else 0), key)
}

/** 一轮开始、结束：结束以后过一段收起的时长（收尾行长出来、运行状态行收回），垫的空白收掉（`release`）。 */
fun Follower.turn(running: Boolean) {
    if (this.running == running) return
    this.running = running
    MotionTrace.frame { "T run=$running" }
    releaseAt = if (running) -1L else System.nanoTime() + (Follower.FOLD_SETTLE_MS * scale).toLong() * 1_000_000L
    wake.trySend(Unit)
}
