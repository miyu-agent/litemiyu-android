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
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.coroutines.coroutineContext
import kotlin.math.abs
import kotlin.math.max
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
 *    [GLIDE_TAU_MS]，目标变了从当前的位置、速度接着追）。一轮结束还垫着的空白，过一段收起的时长以后在 [RELEASE_MS] 里收掉。
 * 2. 清空上下文（[toTop]，`base`）：「上下文已清空」那一行顶到视口最上面，之后从它下面接着排，排满一屏以后照常跟；收空白不越过它。
 *    **内容不满一屏靠上**（网页 `anchorAt` 里的 `0`：从上往下排的列表不满一屏时停在顶上）：倒着排的列表贴着底，所以最老的那一行在视口里时
 *    把它也当成一个 `base`（[topRows]）：底下至少垫到它顶在列表的最上面，收空白、收起、视口变高都不越过它；第一次排版就垫好。
 *    （h49：原来内容的高一律当成很大，不满一屏的那一句靠上只是碰巧垫着空白，一轮结束空白一收，整段往下滑到贴底。）
 * 3. **正文长过视口停住**（[reply]）：在写的那段正文的第一行顶到视口最上面（留 [pinMarginPx]：顶上钉着的那句话的高）就不再跟，人从头往下读；停住以后上面
 *    变短它也钉着；开始下一步（[stepped]）回到最底下接着跟；一段只停一次，人滚过的不动。
 * 4. 点开、收起：被点的那一行留在原地（[pinFor]：这一段时间照最上面那一行钉住，跟着的先拿垫的空白，完了照在不在底下定跟不跟）。
 * 5. 人滚上去就钉住（看着的那几行不被新内容推走，[hold]），真的滚回底才接着跟（[Anchor.followAfter]）；只有手指拖、甩算人滚的。
 *    发出一句话回到最底下（[sent]）。
 * 6. 重做、编辑（[keep]、[sent]、[land]、[forget]）：记住那一句在屏幕上的位置，撤掉的空出来的地方垫着、视口不退，重发的那一句排出来的
 *    那一帧就放回同一个位置（底下的空白垫高或者收矮），这一轮结束以后垫着的照常收。
 * 7. 换会话、载入：直接到位（[reset]；第一次排版没有对比的就不动）。
 * 手机上多出来的键盘：跟着的时候底边跟着键盘走（视口变矮先吃掉垫的空白）；钉着的时候钉的那一行不动。
 * 系统「移除动画」时都直接到位。只要还有没走完的就每一帧走（跟屏幕的帧率，不走 [AnimClock]）；走完了一帧都不多画。
 */
@Stable
class Follower(val state: LazyListState) {
    /** 跟着最新的。 */
    var follow = true
        internal set
    /** 看着的位置比排版低多少（像素，正的是往下）：画的那一步读。 */
    internal val shown = mutableFloatStateOf(0f)

    /** 垫在最底下的空白有多高（像素）：列表第 0 行（[PAD_KEY]）读它。 */
    val padPx = mutableIntStateOf(0)

    /** 在写的那段正文：第一块的 key、还在不在写。每次画的时候由列表交进来。 */
    var reply: Pair<Any, Boolean>? = null

    /** 上面多排出来的一截（像素）：内容往下滑的时候上沿不露空。 */
    var extendPx = 0

    /** 清空的那一行顶上去时上面留多少（像素）。 */
    var marginPx = 0f

    /** 最老的那一行在视口里时，底下垫多高它正好顶在最上面（可以是负的：内容比视口高）；不在视口里的是 null。 */
    internal var fitPad: Float? = null

    /** 「base」的那一行（清空的那一行、最老的那一行）离视口上沿多深（网页的坐标，[absorb] 用）；没有在视口里的是 null。 */
    internal var baseTop: Float? = null

    /** 正文停住时第一行上面留多少（像素）：顶上钉着的那句话（[PinnedSaid]）连下面空的一截那么高，不被它盖住（终端 `first_row`）。 */
    var pinMarginPx = 0f

    /** 系统「移除动画」没开。 */
    var motion = true

    /** 键盘的动画（[Ime]）：键盘在动时还没滑完的跟着它的进度走。 */
    var ime: Ime? = null
    internal var imeLeft = 0

    internal var glide = 0f
    internal var vel = 0f
    internal var bridge = 0f
    internal var pad = 0
    internal var padGoal = 0
    internal var scrollAsk = 0f
    internal var expectHidden = 0f
    internal var expectShown = 0f
    /** 上一帧看得见的每一行的上沿（[edge]）：这一帧和它对，量内容自己挪了多少。 */
    internal val lastEdges = HashMap<Any, Float>()
    internal var lowKey: Any? = null
    internal var basePad = 0
    /** 同 [basePad]，不夹到 0（base 那一行已经顶过了视口上沿是负的）；没有 base 那一行在视口里是 null（[Reveal.before] 用）。 */
    internal var baseRaw: Float? = null
    internal var baseFresh = false
    internal var lastView = 0
    internal var release: Release? = null
    internal var releaseAt = -1L
    internal var pinUntil = 0L
    /** 点开、收起的过渡还在不在走（[pinFor]、[pinHeld]）；钉的时候最多到哪（纳秒）、上一次对账时它在不在走。 */
    internal var pinMoving: (() -> Boolean)? = null
    internal var pinCap = 0L
    internal var pinWasMoving = false
    internal var pinning = false
    /** 被点的那一行还能往下落多少（像素，[PinLand]）：点的时候它在视口上面，收起的那几帧先让它落到视口上沿。 */
    internal var pinDrop = 0f
    /** 视口（列表那一块）的上沿在窗口里的位置：[Pinner] 照它判被点的那一行在不在视口上面。 */
    var viewTop = 0f
    internal var running = false
    internal var lastNanos = -1L
    internal var pinKey: Any? = null
    internal val pinned = HashSet<Any>()
    internal var baseKey: Any? = null
    /** 重做、编辑记下的那一句的位置（[keep]）、什么时候记的、重发的那一句（[sent] 以后，[land] 照它放）。 */
    internal var kept: Float? = null
    internal var keptAt = 0L
    internal var arriving: Any? = null
    internal var dragFrom: Pair<Int, Int>? = null
    /** 人的手（[HandScroll]）：列表里面一块交给列表的拖、惯性也算人在滚（[touching]）。 */
    internal val hand = Hand()
    /** 回到底部、跳转自己在滚（停下时照在不在底下定跟不跟，[drive]）。 */
    internal var auto = false
    private val handScroll = HandScroll(this)
    /** 自己滚了（[frame] 里换成真的滚动）、列表没当场重排、还没对过账的那一截（行的上沿挪了多少）：[resync] 照它扣回去。 */
    internal var unseen = 0f
    internal var scale = 1f
    /**
     * 底下被占掉多少（补充一，「贴着输入框的东西出现和消失」只走这里）：输入区上面那一叠（提示条、运行状态行、排着的话、确认的抽屉……）
     * 和键盘出来时先吃掉垫的空白，吃掉的记下来，分键盘和别的两份（[measured]）；它们收回去时一轮在跑的只把吃掉的那么多垫回去（和出来
     * 以前一样），多出来的那一截（出来时把正文顶上去的）正文跟着输入区落回去。发出一句话的那一会儿（[sentUntil]：键盘收起、编辑那一条
     * 变成运行状态行、排着的那一条发出去）照旧全垫（你的那句话不先跟着往下、再被第一步推上来）。人一滚、换会话、回到底部就忘掉。
     */
    internal var ateKb = 0
    internal var ateDock = 0
    /** 垫着的空白里给在长、还没长完的那一样（[DockMotion.growing]）留着的那一截（[Reveal.heldFor]）：它吃掉的不记账。 */
    internal var growPad = 0
    /**
     * 还没滑上来的（[glide]）里键盘弹出时吃不掉、藏起来等那一叠收的时候露的那一截（[Reveal.hide]）：那一叠收让出来的露它，等于键盘吃掉了那一叠
     * 让出来的空白，记进 [ateKb]（[Reveal.keyboardTook]），键盘收起时垫回。
     */
    internal var hiddenKb = 0
    /** 键盘要弹出来了（字放回输入框：撤回排着的话、填了命令，[keyboardComing]）、还没开始动，到这一刻（纳秒）为止。 */
    internal var kbComingUntil = 0L
    /**
     * 垫着的空白里本该跟着输入区落回去、因为键盘马上要弹出来（或者正在弹出）先垫着的那一截（[Reveal.keyboardIncoming]）：键盘吃掉它不记账，
     * 收起时正文照常落回；键盘没来、没吃完的照收空白那样慢慢落（[Release.to]）。
     */
    internal var fallPad = 0
    internal var sentUntil = 0L
    /** 键盘上一次露着多高；它上一次变的时刻（纳秒）、那以后视口变过没有（[Reveal.keyboardMoved]：视口比键盘晚一帧）。 */
    internal var lastIme = 0; internal var imeMovedAt = 0L; internal var imeViewSeen = true
    /** 键盘这一趟是在收（上一次在动时看的，键盘停下的那一帧也照它）。 */
    internal var imeClosing = false
    /** 上一次对账时视口在变高（[frame] 这一帧不滑还没滑上来的，用过就清）。 */
    internal var growing = false
    internal var dispatching = false
    internal var keepTop: Pair<Any, Float>? = null
    /** [keepTop] 那一行在列表里的序号（它在新的排版里不在视口里时先滚到它）；不知道是 -1。 */
    internal var keepIndex = -1
    internal var remeasured = false
    internal var dispTop = 0f
    internal var dispLow = 0f
    internal var carryTop = 0f
    internal var carryLow = 0f
    internal val nudge = mutableIntStateOf(0)
    /** 转屏、改字体、换语言以后的重排（[reflowed]）。 */
    internal val reflow = Reflow()

    internal val wake = Channel<Unit>(Channel.CONFLATED)

    /** 收垫着的空白：从 [from] 收到 [to]（0 是全收；只收 [fallPad] 那一截的不到 0）。 */
    internal class Release(val from: Int, val start: Long, val to: Int = 0)

    /** 修饰列表：上面多排 [extendPx]、往上挪回去，图层的位移是 [shown]；排完版对账。 */
    fun modifier(): Modifier = Modifier.nestedScroll(handScroll).layout { m, c ->
        val h = if (c.hasBoundedHeight) c.maxHeight else 0
        val p = m.measure(Constraints(c.minWidth, c.maxWidth, h + extendPx, h + extendPx))
        // 读它：滚的那一下里有交给下一次对账的（[carryTop]）时 [frame] 改它，下一帧一定再对一次账（列表自己没变时不会重排）
        nudge.intValue
        Snapshot.withoutReadObservation { measured(state.layoutInfo) }
        layout(p.width, h) { p.placeWithLayer(0, -extendPx) { translationY = shown.floatValue } }
    }

    internal fun atBottom() = !state.canScrollBackward

    /** 一行的上沿离视口下沿多高（倒着排：offset 是从下沿量到这一行的下沿）。 */
    internal fun LazyListItemInfo.edge(): Float = (offset + size).toFloat()

    /** 排完版、画以前：这一帧内容自己变了多少，分给垫的空白、当场补位、慢慢走。 */
    internal fun measured(info: LazyListLayoutInfo) {
        unseen = 0f
        val view = info.viewportEndOffset - info.viewportStartOffset - extendPx
        val items = info.visibleItemsInfo
        val top = items.maxByOrNull { it.index }
        val imeNow = ime?.shown() ?: 0
        val imeMovedNow = imeNow != lastIme
        lastIme = imeNow
        val nowNs = System.nanoTime()
        if (imeMovedNow) { imeMovedAt = nowNs; imeViewSeen = false }
        // 转屏、改字体、换语言以后整个重排了：照最上面看得见的那一条放回去（[reflowed]），这一帧走下面「第一次排版」那一支
        reflowed(items, info.viewportSize.width)
        // 内容自己挪了多少：照上一帧也看得见的、最上面的那一行量（原来只认上一帧最上面那一行，它这一帧被顶出视口时当成「一下翻过了
        // 一屏」不补，h43 量到底下新来一步时整屏一下跳 172 像素）；钉着的照最下面的那一行量
        var movedTop: Float? = null
        var movedLow: Float? = null
        var topIdx = -1
        var lowIdx = Int.MAX_VALUE
        for (it in items) {
            val e = lastEdges[it.key] ?: continue
            if (it.index > topIdx) {
                topIdx = it.index
                movedTop = it.edge() - e
            }
            if (it.key != PAD_KEY && it.index < lowIdx) {
                lowIdx = it.index
                movedLow = it.edge() - e
                lowKey = it.key
            }
        }
        // 最底下那一行和最上面那一行之间新插进来的行（上一帧没有的）有多高：它们是新来的，不是「不在最底下的一行在长」（[Reveal.midOf]）
        val inserted = items.sumOf { if (lastEdges[it.key] == null && it.index in (lowIdx + 1) until topIdx) it.size else 0 }.toFloat()
        lastEdges.clear()
        for (it in items) lastEdges[it.key] = it.edge()
        noteTop(items, view)
        // 清空过的那一行、最老的那一行在视口里时，底下至少垫到它顶在最上面（收空白不越过它，miyu-web `release` 的 `base` 和
        // `anchorAt` 的 `0`：内容不满一屏时靠上）
        topRows(info, view)
        val dv = if (lastView > 0) view - lastView else 0
        lastView = view
        // 自己让它挪的：看不出来的（换成真的滚动、真的空白）这一帧补上，看得出来的（收空白）不补
        val hidden = expectHidden
        val seen = expectShown
        expectHidden = 0f
        expectShown = 0f
        bridge += hidden
        if (dispatching) {
            // 自己在滚（[frame] 里换成真的滚动）：整个列表一起挪了 movedTop，看着不动。量到的里面不是滚出来的那一截（同一帧里展开的动画
            // 也走了一帧、内容自己变了）滚完由 [frame] 记成 [carryTop]，下一次对账照规矩分；原来它被当成自己滚的补在位移里，之后成了
            // 没主的补位被慢慢滑走（h49 量到点开一段时最上面那一句漂了 18 像素）。这一次没用上的预期也留给下一次
            remeasured = true
            expectHidden += hidden
            expectShown += seen
            bridge -= hidden
            dispTop += movedTop ?: 0f
            dispLow += movedLow ?: movedTop ?: 0f
            bridge += movedTop ?: 0f
            write()
            return
        }
        if (carryTop != 0f || carryLow != 0f) {
            bridge -= carryTop
            movedTop = movedTop?.plus(carryTop)
            movedLow = movedLow?.plus(carryLow)
            carryTop = 0f
            carryLow = 0f
        }
        if (movedTop == null || top == null || view <= 0) {
            // 第一次排、换了会话、一下翻过了一屏：直接到位
            bridge = 0f
            // 不满一屏的（载入的短会话、空会话发出第一句、切到一个短会话）：这一帧就靠上，不先贴着底画一帧
            if (basePad > padGoal) {
                padGoal = basePad
                bridge = -(padGoal - pad).toFloat()
                MotionTrace.frame { "B first pad=$padGoal" }
            }
            // 切回来时不在跟的（停在长回答的第一行、人翻上去看的）：离开时看着的那一行照旧在屏幕上原来的地方（离开以后运行状态行、
            // 提示条变了，视口的高不一样了；倒着排的列表是贴着底放回去的，不补就差这么一截）
            val k = keepTop
            keepTop = null
            if (k != null && !follow && view > 0) {
                val row = items.firstOrNull { it.key == k.first }
                if (row != null) {
                    hold(k.second - view + row.edge())
                } else if (keepIndex >= 0) {
                    // 那一行在新的排版里不在视口里（转横屏以后视口矮了，倒着排的列表照最底下那一行留位置，原来最上面那一行离它一屏多）：
                    // 先滚到它，下一帧（参照清掉，还走这一支）照它放。只试一次（行的序号对不上就算了）。原来找不到就不管，转横屏以后
                    // 往上翻着的位置丢了，停在原来最底下那一行附近（帮手九十二：最上面是第 6 节的引用，转横、回竖以后成了第 1 节）
                    state.requestScrollToItem(keepIndex)
                    keepTop = k
                    lastEdges.clear()
                    MotionTrace.frame { "R seek index=$keepIndex" }
                }
                keepIndex = -1
                if (busy()) wake.trySend(Unit)
            }
            land(items, view)
            write()
            if (busy()) wake.trySend(Unit)
            return
        }
        // 键盘在动：还没滑完的照键盘的进度缩，和键盘同时停（两样一起是同一条曲线，不先往下再往上）。在排版这一步做：键盘的位置和
        // 这一帧的视口是同一个数，不差一帧
        val l = ime?.left() ?: 0
        // 这一帧视口的变化是不是键盘的（键盘在动，或者露着的高度变了）
        val kb = l > 0 || Reveal.keyboardMoved(imeMovedNow, !imeViewSeen && nowNs - imeMovedAt < (IME_LAG_MS * max(scale, 1f)).toLong() * 1_000_000L)
        if (dv != 0 && !imeMovedNow) imeViewSeen = true
        // 只在键盘弹出时：键盘收起时视口变高，还没滑上来的由下面拿视口多出来的抵掉（藏着的露出来），不再照键盘的进度往上滑
        // （h49 量到键盘弹着发一句很快结束的话、键盘收起时内容先往上滑 28 像素，一轮结束再落回来）。照键盘往哪走分，不照这一帧视口
        // 变没变高分：视口比键盘晚一帧、键盘最后一截低于输入框那一行时视口不动，那几帧 dv 是 0，原来被当成「弹出」照进度缩，
        // 还没滑上来的被提前推上来 2～15 像素、之后视口变高时再落回（h77 逐帧量到的「先顶上去再落回」就是它）
        if (l > 0) imeClosing = ime?.closing() == true
        val kg = Reveal.keyboardGlide(glide, imeLeft, l, dv, imeClosing)
        if (kg != glide) {
            glide = kg
            vel = 0f
        }
        imeLeft = l
        // 视口在变高（键盘在收、输入框上面那一叠在收）：这一帧之后的一帧还没滑上来的不自己滑（[frame]），只由视口多出来的露出来
        if (Reveal.growing(dv, l, imeClosing)) growing = true
        MotionTrace.frame { "Q view=$view dv=$dv mt=${movedTop.roundToInt()} hid=${hidden.roundToInt()} seen=${seen.roundToInt()} ime=$imeNow l=$l cl=$imeClosing gl=${glide.roundToInt()} br=${bridge.roundToInt()} pad=$pad pg=$padGoal bp=$basePad fit=${fitPad?.roundToInt()} run=$running top=${top.key.toString().takeLast(6)}@${top.edge().roundToInt()} kb=$kb ak=$ateKb ad=$ateDock al=${DockMotion.ledger.total()}" }
        // 人的手在滚（列表自己的拖、甩，或者里面一块交给列表的，[touching]）：钉、补位都不和它抢，这一帧列表挪的全是人滚的
        val touched = touching()
        if (pinHeld(System.nanoTime()) && !touched) {
            // 点开、收起（[pinFor]，网页 `toggled` 的 `hold`）：被点的那一行不动，就是它上面的都不动，照最上面那一行钉住。跟着、在底下的
            // 先拿垫的空白（变高的吃掉、变矮的垫上，同网页 hold 时 spacer 照 `padFor` 变）：不满一屏的往下长、往上收，上面一个像素不动；
            // 垫的不够的才滚（离开底，收完照在不在底下定跟不跟）。原来交给 [Pinner] 滚列表：垫着空白时它把列表滚离了底，钉的时间又
            // 不跟动画时长系数，钉完照最底下那一行钉，展开的那一截把上面整个顶上去（h49 量到点开一段 u1 往上 406 像素）
            // 视口同时变了高（一轮结束时运行状态行收回、提示条出来）也算：被点的那一行在屏幕上不动，不是离视口底边的距离不动（h62：
            // 原来不扣，点开以后一轮正好结束，列表已经翻到顶、视口变高时它自己贴着顶不动，这里又补了一遍、滚不动的慢慢滑走，漂了 88 像素）
            // 被点的那一行点的时候在视口上面（[pinDrop]）：上面收矮的先不补，它跟着落到视口上沿，落够了剩下的照旧钉（[PinLand]）
            val taken = PinLand.take(movedTop - hidden - seen - dv, pinDrop)
            if (taken.left != pinDrop) MotionTrace.frame { "TG drop=${(pinDrop - taken.left).roundToInt()} left=${taken.left.roundToInt()}" }
            pinDrop = taken.left
            val m = taken.pin
            if (abs(m) >= 0.5f) {
                var rest = m
                if (follow && atBottom()) {
                    val use = if (m > 0f) min(padGoal.toFloat(), m) else m
                    padGoal -= use.roundToInt()
                    bridge += use
                    rest = m - use
                }
                if (abs(rest) >= 0.5f) hold(rest)
                MotionTrace.frame { "TG m=${m.roundToInt()} pad=$padGoal rest=${rest.roundToInt()}" }
            }
            write()
            if (busy()) wake.trySend(Unit)
            return
        }
        if (touched) {
            MotionTrace.frame { "SC scrolling mt=${movedTop.roundToInt()} pin=${System.nanoTime() < pinUntil} list=${state.isScrollInProgress}" }
            write()
            return
        }
        if (pinning) {
            // 点开、收起完了：照在不在底下定跟不跟（网页 `toggled` 的定时器）
            pinning = false
            pinDrop = 0f
            follow = atBottom()
            // 收起留下的空白：没在跑的当场照 release 收掉（第 2 条「没在跑的时候底下变矮了」），不一直垫到下一轮（[PinLand.releaseAfter]）
            if (follow && release == null && releaseAt < 0 && PinLand.releaseAfter(running, padGoal, basePad, kept != null)) {
                releaseAt = System.nanoTime()
                MotionTrace.frame { "PIN end release pad=$padGoal base=$basePad" }
            }
        }
        // 输入框上面那一叠里各样这一次变了多少（谁吃的空白记在谁的账上，[DockLedger]）
        val dd = DockMotion.ledger.step()
        if (follow && atBottom()) {
            // 最底下那一行（上一帧也在的、最低的那一行）以上长出来的：它下面的不该被推下去（[followFrame] 的 mid）
            followFrame(view, dv, l, kb, movedTop - hidden - seen, dd, items, Reveal.midOf(movedTop, movedLow, inserted))
        } else {
            // 钉着：看着的那几行不动（最底下看得见的那一行的上沿），键盘弹出、收起也一样
            val ext = (movedLow ?: movedTop) - hidden - seen - dv
            if (abs(ext) >= 0.5f) {
                MotionTrace.frame { "h low=${movedLow?.roundToInt()} top=${movedTop.roundToInt()} hidden=${hidden.roundToInt()} seen=${seen.roundToInt()} dv=$dv key=$lowKey" }
                hold(ext)
            }
        }
        land(items, view)
        write()
        if (busy()) wake.trySend(Unit)
    }

    /** 钉着：看着的不动，这一帧补上，下一帧换成真的滚动。 */
    internal fun hold(ext: Float) {
        if (motion) bridge += ext
        scrollAsk += ext
        MotionTrace.frame { "H ext=${ext.roundToInt()} bridge=${bridge.roundToInt()} ask=${scrollAsk.roundToInt()}" }
    }

    internal fun write() {
        val y = glide + bridge
        if (shown.floatValue != y) shown.floatValue = y
    }

    internal fun busy() = pinning || glide != 0f || vel != 0f || abs(bridge) >= 0.5f || scrollAsk != 0f || padGoal != pad || release != null || releaseAt >= 0 || (fallPad > 0 && follow)

    /** 上一次最底下那一行变了的时候，你说的每一句的 key（[MessageList] 认「多了哪一句」用）。 */
    var lastUsers: Set<Any> = emptySet()

    /** 上一次画的时候最底下那一行的 key（[MessageList] 认「新到的」用；切回来时照现在的算，离开的时候到的不算新到的）。 */
    var lastBottom: Any? = null

    companion object {
        /** 列表里垫空白的那一行的 key（第 0 行，贴着底）。 */
        const val PAD_KEY = "follower-pad"

        /**
         * 弹簧的时间常数：miyu-web 跟到底是指数逼近 τ=240 ms（`layout.json` 的 `glide_ms`），临界阻尼的弹簧平均要走 2τ，取一半，
         * 走完的快慢和它一样，起步不猛。
         */
        const val GLIDE_TAU_MS = 120f

        /** 一轮结束以后过这么久再收空白（收尾行长出来、运行状态行收回走完；miyu-web 等 `fold_ms`）。 */
        const val FOLD_SETTLE_MS = Tl.FOLD_MS.toLong()

        /** 收空白多长（miyu-web `layout.json` 的 `release_ms`）。 */
        const val RELEASE_MS = 320f

        /** 底下最多垫视口的几成：miyu-web `follow_keep` 0.4 是最新的底边最多退到视口从上往下四成处。 */
        const val KEEP = 0.6f

        /** 正文停住时第一行上面留多少（miyu-web `layout.json` 的 `pin_margin`，16 px）。 */
        const val PIN_MARGIN_DP = 16

        /** 当作内容的高（只用来避开「停在顶上」的规矩，见 [absorb]）。 */
        internal const val LARGE = 1e7f
    }
}
