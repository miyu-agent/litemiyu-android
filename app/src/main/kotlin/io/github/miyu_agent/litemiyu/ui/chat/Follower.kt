package io.github.miyu_agent.litemiyu.ui.chat

import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.lazy.LazyListItemInfo
import androidx.compose.foundation.lazy.LazyListLayoutInfo
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.coroutines.coroutineContext
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * 对话列表的位置只有这一个主人（docs/02 第十一节）。规矩整套照 miyu-web `src/ui/follow.js`（开头的注释是全文），算数的纯函数是
 * [Anchor]（`src/model/anchor.js`）。别处不直接滚列表。
 *
 * 手机上的列表是倒着排的（第 0 行贴着底），排版永远是「最终的样子」；看着的位置 = 排版的位置 + 一个只在画的那一步读的位移
 * （[shown]，图层的 translationY）。每一帧排完版、画以前对一次账（[measured]）：量出这一帧内容自己变了多少（外来的变化），换成网页的
 * 坐标交给 [Anchor.anchorAt] 算视口该到哪、底下垫多高，再定哪一截当场补上（看着不动）、哪一截慢慢走：
 * 1. **跟着最新的时视口只往下走、不往回退**：内容变短时停在到过的最深处，底下垫一块空白（[PAD_KEY] 那一行，真的空行）等接下来的字
 *    填上；收得多、最新的要整个退到视口上面去的，最新的底边留在视口从上往下四成（[KEEP]）。往下走是滑过去的（弹簧 [Spring]，
 *    [GLIDE_TAU_MS]，目标变了从当前的位置、速度接着追）；一段时间线收起时（[folding]）往上退的那一截不滑，跟着收起的动画一帧一帧走
 *    （同时开始、同样长、同一条曲线）。一轮结束还垫着的空白，收起走完以后在 [RELEASE_MS] 里收掉。
 * 2. 清空上下文（[toTop]，`base`）：那一行顶到视口最上面，之后从它下面接着排。（应用里还没有这一行，口子留着。）
 * 3. **正文长过视口停住**（[reply]）：在写的那段正文的第一行顶到视口最上面（留 [PIN_MARGIN_DP]）就不再跟，人从头往下读；停住以后上面
 *    变短它也钉着；开始下一步（[stepped]）回到最底下接着跟；一段只停一次，人滚过的不动。
 * 4. 点开、收起：被点的那一行留在原地（[Pinner]；这一段时间不对账，[pinFor]）。
 * 5. 人滚上去就钉住（看着的那几行不被新内容推走，[hold]），真的滚回底才接着跟（[Anchor.followAfter]）；只有手指拖、甩算人滚的。
 *    发出一句话回到最底下（[sent]）。
 * 6. 重做、编辑（[keep]、[arrived]、[forget]）：口子留着，按钮下一个帮手做。
 * 7. 换会话、载入：直接到位（[reset]；第一次排版没有对比的就不动）。
 * 手机上多出来的键盘：跟着的时候底边跟着键盘走（视口变矮先吃掉垫的空白）；钉着的时候钉的那一行不动。
 * 系统「移除动画」时都直接到位。只要还有没走完的就每一帧走（跟屏幕的帧率，不走 [AnimClock]）；走完了一帧都不多画。
 */
@Stable
class Follower(val state: LazyListState) {
    /** 跟着最新的。 */
    var follow = true
        private set

    /** 看着的位置比排版低多少（像素，正的是往下）：画的那一步读。 */
    private val shown = mutableFloatStateOf(0f)

    /** 垫在最底下的空白有多高（像素）：列表第 0 行（[PAD_KEY]）读它。 */
    val padPx = mutableIntStateOf(0)

    /** 在写的那段正文：第一块的 key、还在不在写。每次画的时候由列表交进来。 */
    var reply: Pair<Any, Boolean>? = null

    /** 上面多排出来的一截（像素）：内容往下滑的时候上沿不露空。 */
    var extendPx = 0

    /** 正文停住时第一行上面留多少（像素）。 */
    var marginPx = 0f

    /** 系统「移除动画」没开。 */
    var motion = true

    /** 键盘的动画（[Ime]）：键盘在动时还没滑完的跟着它的进度走。 */
    var ime: Ime? = null
    private var imeLeft = 0

    private var glide = 0f
    private var vel = 0f
    private var bridge = 0f
    private var pad = 0
    private var padGoal = 0
    private var scrollAsk = 0f
    private var expectHidden = 0f
    private var expectShown = 0f
    private var topRef: Pair<Any, Float>? = null
    private var lowRef: Pair<Any, Float>? = null
    private var lastView = 0
    private var release: Release? = null
    private var releaseAt = -1L
    private var pinUntil = 0L
    private var foldUntil = 0L
    private var running = false
    private var lastNanos = -1L
    private var pinKey: Any? = null
    private val pinned = HashSet<Any>()
    private var baseKey: Any? = null
    private var kept: Float? = null
    private var dragFrom: Pair<Int, Int>? = null
    private var scale = 1f
    private var dispatching = false
    private var keepTop: Pair<Any, Float>? = null
    private var remeasured = false

    private val wake = Channel<Unit>(Channel.CONFLATED)

    private class Release(val from: Int, val start: Long)

    /** 修饰列表：上面多排 [extendPx]、往上挪回去，图层的位移是 [shown]；排完版对账。 */
    fun modifier(): Modifier = Modifier.layout { m, c ->
        val h = if (c.hasBoundedHeight) c.maxHeight else 0
        val p = m.measure(Constraints(c.minWidth, c.maxWidth, h + extendPx, h + extendPx))
        Snapshot.withoutReadObservation { measured(state.layoutInfo) }
        layout(p.width, h) { p.placeWithLayer(0, -extendPx) { translationY = shown.floatValue } }
    }

    private fun atBottom() = !state.canScrollBackward

    /** 一行的上沿离视口下沿多高（倒着排：offset 是从下沿量到这一行的下沿）。 */
    private fun LazyListItemInfo.edge(): Float = (offset + size).toFloat()

    /** 排完版、画以前：这一帧内容自己变了多少，分给垫的空白、当场补位、慢慢走。 */
    private fun measured(info: LazyListLayoutInfo) {
        val view = info.viewportEndOffset - info.viewportStartOffset - extendPx
        val items = info.visibleItemsInfo
        val top = items.maxByOrNull { it.index }
        val low = items.filter { it.key != PAD_KEY }.minByOrNull { it.index }
        val movedTop = topRef?.let { (k, e) -> items.firstOrNull { it.key == k }?.let { it.edge() - e } }
        val movedLow = lowRef?.let { (k, e) -> items.firstOrNull { it.key == k }?.let { it.edge() - e } }
        topRef = top?.let { it.key to it.edge() }
        lowRef = low?.let { it.key to it.edge() }
        val dv = if (lastView > 0) view - lastView else 0
        lastView = view
        // 自己让它挪的：看不出来的（换成真的滚动、真的空白）这一帧补上，看得出来的（收空白）不补
        val hidden = expectHidden
        val seen = expectShown
        expectHidden = 0f
        expectShown = 0f
        bridge += hidden
        if (dispatching) {
            // 自己在滚（[frame] 里换成真的滚动）：整个列表一起挪了 movedTop，看着不动
            remeasured = true
            bridge += movedTop ?: 0f
            write()
            return
        }
        if (movedTop == null || top == null || view <= 0) {
            // 第一次排、换了会话、一下翻过了一屏：直接到位
            bridge = 0f
            // 切回来时不在跟的（停在长回答的第一行、人翻上去看的）：离开时看着的那一行照旧在屏幕上原来的地方（离开以后运行状态行、
            // 提示条变了，视口的高不一样了；倒着排的列表是贴着底放回去的，不补就差这么一截）
            val k = keepTop
            keepTop = null
            if (k != null && !follow && view > 0) {
                items.firstOrNull { it.key == k.first }?.let { hold(k.second - view + it.edge()) }
                if (busy()) wake.trySend(Unit)
            }
            write()
            return
        }
        // 键盘在动：还没滑完的照键盘的进度缩，和键盘同时停（两样一起是同一条曲线，不先往下再往上）。在排版这一步做：键盘的位置和
        // 这一帧的视口是同一个数，不差一帧
        val l = ime?.left() ?: 0
        if (imeLeft > 0 && glide != 0f) {
            glide = if (l > 0) glide * (l.toFloat() / imeLeft).coerceAtMost(1f) else 0f
            vel = 0f
            if (abs(glide) < 0.5f) glide = 0f
        }
        imeLeft = l
        if (state.isScrollInProgress || System.nanoTime() < pinUntil) {
            write()
            return
        }
        if (follow && atBottom()) {
            // 键盘弹出（视口变矮）：先吃掉垫的空白（内容不动），剩下的跟着输入框走；收起（变高）跟着走
            if (dv < 0 && motion) {
                val use = min(padGoal, -dv)
                padGoal -= use
                bridge += use
            }
            val ext = movedTop - hidden - seen
            if (abs(ext) >= 0.5f) absorb(ext, view, items)
        } else {
            // 钉着：看着的那几行不动（最底下看得见的那一行的上沿），键盘弹出、收起也一样
            val ext = (movedLow ?: movedTop) - hidden - seen - dv
            if (abs(ext) >= 0.5f) {
                MotionTrace.frame("h low=${movedLow?.roundToInt()} top=${movedTop.roundToInt()} hidden=${hidden.roundToInt()} seen=${seen.roundToInt()} dv=$dv key=${lowRef?.first}")
                hold(ext)
            }
        }
        write()
        if (busy()) wake.trySend(Unit)
    }

    /**
     * 跟着最新的时底下变了 [ext]（正的是变高）：换成网页的坐标（内容的上沿是 0，往下为正）问 [Anchor.anchorAt]、[Anchor.pinAt]。
     * 内容的高当成很大（只看差）。
     */
    private fun absorb(ext: Float, view: Int, items: List<LazyListItemInfo>) {
        if (!motion) {
            glide = 0f
            vel = 0f
            padGoal = 0
            return
        }
        // 垫空白那一行至少 1 像素：那 1 像素算在内容里
        val padLayout = pad
        // 内容的高一律当成很大：网页的列表从上往下排，不够一屏的停在顶上；这里倒着排，不够一屏的贴着底，「停在顶上」的规矩用不上
        val natural = LARGE
        // 视口的上沿在内容里多深：照看着的算（缓着的时候内容变矮，停在真到的地方），是内容变了以前的那个位置
        val seenBottom = view - padLayout + glide + bridge
        val floor = natural - seenBottom - ext
        val base = baseKey?.let { k -> items.firstOrNull { it.key == k }?.let { natural - (it.edge() - padLayout) - marginPx } } ?: 0f
        val at = Anchor.anchorAt(floor, view.toFloat(), natural, view * (1 - KEEP), base)
        var target = at.top
        var pinNow = false
        val r = reply
        if (r != null && r.second && r.first !in pinned) {
            val start = items.firstOrNull { it.key == r.first }?.let { natural - (it.edge() - padLayout) }
            // 照「贴底时视口在哪」判断长没长过视口（不算垫着的空白）：一段收起留下的空白不让一段放得下的正文停住
            // （h37 实测：放得下的回答停住以后，一轮结束底下留着一截空白、露着「回到底部」）
            val p = Anchor.pinAt(natural - view, start, marginPx)
            if (p.pinned) {
                target = p.top
                pinNow = true
            }
        }
        // 最终的排版（底下垫 goal、离开底 away）把视口的上沿放在 target：贴底时上沿在 natural + goal - view，离开底 away 再浅 away
        var goal = (target + view - natural).roundToInt()
        var away = 0f
        if (goal < 0) {
            // 视口比底浅（停住的正文）：不垫，差的换成真的滚动（离开底）
            away = -goal.toFloat()
            goal = 0
        }
        // 现在的排版视口上沿在 layoutTop，看着的要在 floor（上面的内容不动）：差的这一帧补（bridge 等排版换过去以后归零），
        // target - floor 是要慢慢走的（往上退的一段在收起时不滑，随收起的每一帧走）
        val layoutTop = natural + pad - view
        val move = target - floor
        val folding = move < 0 && System.nanoTime() < foldUntil
        val g = if (folding) 0f else move
        glide = g.coerceIn(-view.toFloat(), extendPx.toFloat())
        // 滑不下的（超过上面多排的那一截）直接到
        bridge = layoutTop - target + (g - glide)
        padGoal = goal
        if (away > 0f) scrollAsk += away
        if (pinNow && r != null) {
            follow = false
            pinKey = r.first
            pinned += r.first
            MotionTrace.frame("P pin reply=${r.first} away=${away.roundToInt()}")
        }
        MotionTrace.frame("D ext=${ext.roundToInt()} floor=${(floor - natural).roundToInt()} top=${(target - natural).roundToInt()} pad=$goal glide=${glide.roundToInt()} fold=$folding")
    }

    /** 钉着：看着的不动，这一帧补上，下一帧换成真的滚动。 */
    private fun hold(ext: Float) {
        if (motion) bridge += ext
        scrollAsk += ext
        MotionTrace.frame("H ext=${ext.roundToInt()} bridge=${bridge.roundToInt()} ask=${scrollAsk.roundToInt()}")
    }

    private fun write() {
        val y = glide + bridge
        if (shown.floatValue != y) shown.floatValue = y
    }

    private fun busy() = glide != 0f || vel != 0f || abs(bridge) >= 0.5f || scrollAsk != 0f || padGoal != pad || release != null || releaseAt >= 0

    /** 一轮开始、结束：结束以后等收起走完，垫的空白收掉（`release`）。 */
    fun turn(running: Boolean) {
        if (this.running == running) return
        this.running = running
        releaseAt = if (running) -1L else System.nanoTime() + (FOLD_SETTLE_MS * scale).toLong() * 1_000_000L
        wake.trySend(Unit)
    }

    /** 一段时间线自己收起来了（开口、一轮结束）：这段时间里往上退的跟着收起走。 */
    fun folding() {
        foldUntil = System.nanoTime() + (Tl.FOLD_MS * scale).toLong() * 1_000_000L
    }

    /** 发出了一句：回到最底下跟着；垫的空白先给这句话填，剩下的收掉。 */
    fun sent() {
        follow = true
        pinKey = null
        if (kept == null) releaseAt = System.nanoTime()
        wake.trySend(Unit)
    }

    /** 开始下一步了（思考、调工具）：停住着、人没滚过的，回到最底下接着跟。 */
    fun stepped() {
        if (pinKey == null) return
        pinKey = null
        follow = true
        state.requestScrollToItem(0)
    }

    /** 底下多出新的一行：跟着的时候排到第 0 行（倒着排的列表照 key 认住原来那一行，不要求的话就不跟了）。 */
    fun newBottom() {
        if (follow) state.requestScrollToItem(0)
    }

    /** 清空了上下文：那一行（[key]）顶到视口最上面，之后从它下面接着排。 */
    fun toTop(key: Any) {
        baseKey = key
        follow = true
        pinKey = null
    }

    /** 重做开始：记住那一句（看着的上沿离视口上沿 [topPx]），撤掉的空出来的地方垫着。 */
    fun keep(topPx: Float) {
        kept = topPx
        follow = true
        pinKey = null
    }

    /** 重做没发成。 */
    fun forget() {
        kept = null
    }

    /** 重发的那一句来了（看着的上沿离视口上沿 [topPx]）：放回原来的位置。 */
    fun arrived(topPx: Float) {
        val want = kept ?: return
        kept = null
        hold(topPx - want)
        wake.trySend(Unit)
    }

    /** 点开、收起：钉住被点的那一行（[Pinner]）的这一段时间里不对账，滚动交给它。 */
    fun pinFor(ms: Long) {
        pinUntil = System.nanoTime() + ms * 1_000_000L
        glide = 0f
        vel = 0f
        write()
    }

    /** 「回到底部」。 */
    suspend fun toBottom() {
        stopMotion()
        follow = true
        pinKey = null
        state.animateScrollToItem(0)
    }

    /** 跳到倒着数第 [index] 行，让它停在看得见的区域的最上面。 */
    suspend fun jump(index: Int) {
        stopMotion()
        follow = false
        state.scrollToItem(index)
        val info = state.layoutInfo
        val item = info.visibleItemsInfo.firstOrNull { it.index == index } ?: return
        val room = info.viewportEndOffset - info.viewportStartOffset - extendPx - item.size
        if (room > 0) state.scrollBy(-room.toFloat())
    }

    /**
     * 列表画出来了（这个会话第一次、切回来、从别的页面回来）：直接到位。这一轮已经结束了的，垫着的空白直接收掉（不在眼前放一段收起），
     * 一轮在不在跑记下来（[turn] 不把它当成「刚结束」）。
     */
    fun attach(running: Boolean) {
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
    fun detach() {
        // 不在跟的：记下最上面看得见的那一行离视口上沿多远（[measured] 回来的第一帧照它放）
        val top = state.layoutInfo.visibleItemsInfo.maxByOrNull { it.index }
        keepTop = if (!follow && top != null && lastView > 0) top.key to (lastView - top.edge() + shown.floatValue) else null
        stopMotion()
        if (padGoal < 0) padGoal = 0
        pad = padGoal
        padPx.intValue = pad
        expectHidden = 0f
        expectShown = 0f
        topRef = null
        lowRef = null
        lastView = 0
        imeLeft = 0
        ime = null
        pinUntil = 0L
        foldUntil = 0L
        dragFrom = null
    }

    /** 上一次画的时候最底下那一行的 key（[MessageList] 认「新到的」用；切回来时照现在的算，离开的时候到的不算新到的）。 */
    var lastBottom: Any? = null

    /** 量的时候记的一段（[MotionTrace]）。 */
    fun describe(): String = "y=${shown.floatValue.roundToInt()} glide=${glide.roundToInt()} bridge=${bridge.roundToInt()} pad=$pad follow=$follow pin=${pinKey != null}"

    private fun stopMotion() {
        glide = 0f
        vel = 0f
        bridge = 0f
        scrollAsk = 0f
        release = null
        releaseAt = -1L
        write()
    }

    /** 走表、看人的手：页面在的时候一直挂着，没事做时睡着。 */
    suspend fun run() = coroutineScope {
        launch {
            state.interactionSource.interactions.collect {
                if (it is DragInteraction.Start) {
                    // 人往上滚就算离开（`leave`）：不跟，停住的正文交给人；还没滑完的定在原处，换成真的滚动或者真的空白
                    follow = false
                    pinKey = null
                    dragFrom = state.firstVisibleItemIndex to state.firstVisibleItemScrollOffset
                    bridge += glide
                    if (glide > 0) scrollAsk += glide else padGoal += (-glide).roundToInt()
                    glide = 0f
                    vel = 0f
                    release = null
                    releaseAt = -1L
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

    private fun frame(t: Long) {
        val dt = if (lastNanos < 0) 16f else (t - lastNanos) / 1_000_000f
        lastNanos = t
        MotionTrace.start("follower", "列表的位置")
        // 补位没有对应的变化在路上（空白、滚动都换过去了还剩下的）：跟着的慢慢走掉，钉着的换成真的滚动。不留着一直不动的补位
        if (scrollAsk == 0f && padGoal == pad && expectHidden == 0f && expectShown == 0f && abs(bridge) >= 0.5f && !state.isScrollInProgress) {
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
            val used = state.dispatchRawDelta(want)
            dispatching = false
            if (!remeasured) expectHidden -= used
            MotionTrace.frame("S want=${want.roundToInt()} used=${used.roundToInt()} now=$remeasured")
            // 滚不动的那一截（到头了）：慢慢走过去
            val left = want - used
            if (abs(left) >= 0.5f && motion) {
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
            if (release == null) release = Release(pad, t)
            releaseAt = -1L
        }
        release?.let { r ->
            if (!follow) {
                release = null
            } else {
                val k = if (scale <= 0f || !motion) 1f else ((t - r.start) / 1_000_000f / (RELEASE_MS * scale)).coerceIn(0f, 1f)
                val next = min(pad, (r.from * (1 - k) * (1 - k) * (1 - k)).roundToInt())
                if (next != pad) {
                    expectShown += (next - pad).toFloat()
                    pad = next
                    padGoal = next
                }
                if (k >= 1f || pad == 0) release = null
            }
        }
        if (padPx.intValue != pad) padPx.intValue = pad
        // 键盘在动：还没滑完的在排版那一步照键盘的进度缩（[measured]），这里不走
        if ((ime?.left() ?: 0) > 0) {
            vel = 0f
        } else if (glide != 0f || vel != 0f) {
            val at = Spring.step(glide, vel, 0f, dt, if (scale <= 0f || !motion) 0f else GLIDE_TAU_MS * scale)
            glide = at.pos
            vel = at.vel
        }
        write()
    }

    companion object {
        /** 列表里垫空白的那一行的 key（第 0 行，贴着底）。 */
        const val PAD_KEY = "follower-pad"

        /**
         * 弹簧的时间常数：miyu-web 跟到底是指数逼近 τ=240 ms（`layout.json` 的 `glide_ms`），临界阻尼的弹簧平均要走 2τ，取一半，
         * 走完的快慢和它一样，起步不猛。
         */
        const val GLIDE_TAU_MS = 120f

        /** 一段收完再收空白（miyu-web 等 `fold_ms`）。 */
        const val FOLD_SETTLE_MS = Tl.FOLD_MS.toLong()

        /** 收空白多长（miyu-web `layout.json` 的 `release_ms`）。 */
        const val RELEASE_MS = 320f

        /** 底下最多垫视口的几成：miyu-web `follow_keep` 0.4 是最新的底边最多退到视口从上往下四成处。 */
        const val KEEP = 0.6f

        /** 正文停住时第一行上面留多少（miyu-web `layout.json` 的 `pin_margin`，16 px）。 */
        const val PIN_MARGIN_DP = 16

        /** 当作内容的高（只用来避开「停在顶上」的规矩，见 [absorb]）。 */
        private const val LARGE = 1e7f
    }
}
