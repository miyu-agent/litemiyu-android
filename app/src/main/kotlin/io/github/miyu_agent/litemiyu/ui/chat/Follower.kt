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
 *    [GLIDE_TAU_MS]，目标变了从当前的位置、速度接着追）；一段时间线收起时（[folding]）上面的内容要往下走的那一截一开始就照收完的样子
 *    算好，和收起的动画同时开始、同样长、同一条曲线走过去（不先垫满空白再追着收起走）。一轮结束还垫着的空白，收起走完以后在 [RELEASE_MS] 里收掉。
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
    internal var pinning = false
    internal var fold: FoldPlan? = null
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
    internal var scale = 1f
    /**
     * 底下被占掉多少（补充一，「贴着输入框的东西出现和消失」只走这里）：输入区上面那一叠（提示条、运行状态行、排着的话、确认的抽屉……）
     * 和键盘出来时先吃掉垫的空白，吃掉的记下来，分键盘和别的两份（[measured]）；它们收回去时一轮在跑的只把吃掉的那么多垫回去（和出来
     * 以前一样），多出来的那一截（出来时把正文顶上去的）正文跟着输入区落回去。发出一句话的那一会儿（[sentUntil]：键盘收起、编辑那一条
     * 变成运行状态行、排着的那一条发出去）照旧全垫（你的那句话不先跟着往下、再被第一步推上来）。人一滚、换会话、回到底部就忘掉。
     */
    internal var ateKb = 0
    internal var ateDock = 0
    internal var sentUntil = 0L
    internal var lastIme = 0
    /** 键盘这一趟是在收（上一次在动时看的，键盘停下的那一帧也照它）。 */
    internal var imeClosing = false
    /** 上一次对账时视口在变高（[frame] 这一帧不滑还没滑上来的，用过就清）。 */
    internal var growing = false
    internal var dispatching = false
    internal var keepTop: Pair<Any, Float>? = null
    internal var remeasured = false
    internal var dispTop = 0f
    internal var dispLow = 0f
    internal var carryTop = 0f
    internal var carryLow = 0f
    internal val nudge = mutableIntStateOf(0)
    /** 转屏、改字体、换语言以后的重排（[reflowed]）。 */
    internal val reflow = Reflow()

    internal val wake = Channel<Unit>(Channel.CONFLATED)

    internal class Release(val from: Int, val start: Long)

    /** 修饰列表：上面多排 [extendPx]、往上挪回去，图层的位移是 [shown]；排完版对账。 */
    fun modifier(): Modifier = Modifier.layout { m, c ->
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
        val view = info.viewportEndOffset - info.viewportStartOffset - extendPx
        val items = info.visibleItemsInfo
        val top = items.maxByOrNull { it.index }
        val imeNow = ime?.shown() ?: 0
        val imeMoved = imeNow != lastIme
        lastIme = imeNow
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
                items.firstOrNull { it.key == k.first }?.let { hold(k.second - view + it.edge()) }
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
        val kb = l > 0 || imeMoved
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
        if (System.nanoTime() < pinUntil && !state.isScrollInProgress) {
            // 点开、收起（[pinFor]，网页 `toggled` 的 `hold`）：被点的那一行不动，就是它上面的都不动，照最上面那一行钉住。跟着、在底下的
            // 先拿垫的空白（变高的吃掉、变矮的垫上，同网页 hold 时 spacer 照 `padFor` 变）：不满一屏的往下长、往上收，上面一个像素不动；
            // 垫的不够的才滚（离开底，收完照在不在底下定跟不跟）。原来交给 [Pinner] 滚列表：垫着空白时它把列表滚离了底，钉的时间又
            // 不跟动画时长系数，钉完照最底下那一行钉，展开的那一截把上面整个顶上去（h49 量到点开一段 u1 往上 406 像素）
            // 视口同时变了高（一轮结束时运行状态行收回、提示条出来）也算：被点的那一行在屏幕上不动，不是离视口底边的距离不动（h62：
            // 原来不扣，点开以后一轮正好结束，列表已经翻到顶、视口变高时它自己贴着顶不动，这里又补了一遍、滚不动的慢慢滑走，漂了 88 像素）
            val m = movedTop - hidden - seen - dv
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
        if (state.isScrollInProgress) {
            write()
            return
        }
        if (pinning) {
            // 点开、收起完了：照在不在底下定跟不跟（网页 `toggled` 的定时器）
            pinning = false
            follow = atBottom()
        }
        // 输入框上面那一叠里各样这一次变了多少（谁吃的空白记在谁的账上，[DockLedger]）
        val dd = DockMotion.ledger.step()
        // 视口变高的那一截怎么分（垫、跟着输入区落）照这一帧内容自己变以前的样子判：basePad、fitPad 是照这一帧排完的算的，同一帧底下
        // 长出来的已经把最老的那一行顶上去了，再拿它判，长出来的那截就算了两次（判成落、又交给 absorb 藏着再滑上来）。帮手八十五、九十二：
        // 短内容一轮很快结束，键盘最后一截（视口 +97）和回答长出来（+101）在同一帧，你的那句话一帧往下 97 再约 1 秒滑回来
        val own = movedTop - hidden - seen
        val bp = Reveal.before(baseRaw, own)
        val fit = fitPad?.plus(own)
        if (follow && atBottom()) {
            // 键盘弹出（视口变矮）：先吃掉垫的空白（内容不动），剩下的跟着输入框走；收起（变高）跟着走
            if (dv < 0 && motion) {
                val use = min(padGoal, -dv)
                padGoal -= use
                bridge += use
                // 吃掉的记下来：它收回去时一轮在跑的只垫回这么多，顶上去的那一截正文落回去（补充一）。键盘在收的时候视口变矮的不是键盘
                // （是跟着键盘长出来的运行状态行、输入框上面那一叠），记在那一叠的账上：原来记在键盘上，下一次键盘收起时多垫回这么多，
                // 正文停在比原来高的地方、下面多空一截（帮手六十二那张表「一轮在跑、键盘」消失后差 -19～-27，帮手八十二逐帧查到）
                // 那一叠的：记在这一次长出来的那一样上（它收回去时才垫回，[DockLedger]），分不出是谁的（输入框多了一行）记在 ateDock
                if (Reveal.keyboardAte(kb, imeClosing)) ateKb += use else ateDock += DockMotion.ledger.eat(use, dd)
                // 键盘在收（视口在变高）的时候输入框上面那一叠跟着键盘的进度长出来（发出去那一下运行状态行出来）：吃不掉的不往上推正文，
                // 藏到下沿外面（还没滑上来的），由接着变高的视口露出来。同一帧里先排一遍那一叠长了、视口矮了几像素，再排一遍键盘下去了、
                // 视口高了一截；原来矮的那几像素每帧把正文往上推一点、高的那截只抵还没滑上来的，键盘收完时正文被顶上去 50 多像素，之后再落回（h77）
                val rest = Reveal.hide(-dv, use, l, imeClosing, DockMotion.shrinking())
                if (rest > 0) {
                    glide += rest
                    MotionTrace.frame { "G hide=$rest" }
                }
            }
            // 视口变高（键盘收起、输入区上面那一叠收回去），看着的不动（同一时刻两件事编成一个：h48 量到列表正往上滑时一叠收回去，
            // 内容先跟着往下沉再接着往上滑）：底下还藏着没滑上来的（glide）先拿它抵，等于藏着的露出来；一轮在跑时剩下的垫成空白
            // （follow.js：视口只往下走、不往回退；发出去那一下键盘收起，你的那句话不先跟着往下、再被第一步推上来），一轮结束照常收
            // 底下还藏着没滑上来的（glide）先拿视口多出来的抵：等于藏着的露出来，看着不动（不满一屏的也一样）
            val g = if (dv > 0 && motion) min(max(glide, 0f), dv.toFloat()) else 0f
            glide -= g
            // 一轮在跑时只垫回它出来时吃掉的那么多（同一个来源的：键盘收起垫回键盘吃掉的，提示条收回垫回提示条吃掉的），它出来时
            // 顶上去的那一截正文跟着输入区落回原来的位置（什么都不做就是跟着底边走）。原来一轮在跑时视口变高一律垫成空白（h48 为
            // 发送时键盘收起加的），点掉被系统暂停的提示条以后正文停在被顶上去的地方、下面空着一块（h62 量到一轮在跑时空 304 像素）
            var back = 0
            val settling = releaseAt >= 0 || release != null
            if (dv > 0 && motion) {
                val room = dv - g.roundToInt()
                val ate = if (kb) ateKb else ateDock + DockMotion.ledger.owed(dd)
                val sending = System.nanoTime() < sentUntil
                back = if (sending || settling || !running) 0 else Reveal.fall(room, ate, bp, padGoal)
                if (kb) ateKb = (ateKb - room).coerceAtLeast(0) else ateDock = (ateDock - (room - DockMotion.ledger.repay(dd))).coerceAtLeast(0)
                if (back > 0) MotionTrace.frame { "G back=$back kb=$kb ate=$ate" }
            }
            if (dv > 0 && motion && bp == 0) {
                // 一轮刚结束、垫着的还没收完的（很快结束的一轮，键盘还在收）也垫：和那一块一起收，不先跟着键盘往下
                var rest = if (running || settling) dv - g.roundToInt() - back else 0
                // 视口变高以后内容不满一屏了（键盘弹着时多出一屏、收起后放得下）：只垫到最老的那一行顶在最上面为止，多的那一截跟着键盘
                // 往下落到靠上的位置（网页视口变高时 `floor` 跟着退、停在 `base`），和键盘同时停；不然垫着的一轮结束才收，字那时才往下走
                // 一轮刚结束（settling）不这样落：这时收尾行在长、回答可能一次给完，照现在的内容判「放得下」，先落下去、等收尾行长出来
                // 又滑上去（帮手八十二：真机上内容比一屏长一点、一轮结束时正文先往下 26 像素、停 0.33 秒再往上 40）。都垫上，
                // 收起走完以后照最后的样子一起收（第 2 条的 release），放得下的那时再落到靠上的位置
                rest = Reveal.fitRest(rest, fit, padGoal, glide, settling)
                if (rest > 0) {
                    padGoal += rest
                    bridge -= rest
                    // 空白只有一个主人：在收的停下（发出去那一下 [sent] 叫的收）；一轮在跑时这一块等一轮结束以后一起收，
                    // 一轮已经结束的等键盘停了再照一段收起的时长收（键盘每动一帧往后推）
                    release = null
                    releaseAt = if (running) -1L else System.nanoTime() + (FOLD_SETTLE_MS * scale).toLong() * 1_000_000L
                }
                if (g > 0f || rest > 0) MotionTrace.frame { "G dv=$dv glide=${g.roundToInt()} pad=$rest" }
            }
            // 清空过的那一行还顶在上面（底下垫着）：视口变高（键盘收起）也不往下走，多出来的垫上（miyu-web `anchor` 里视口变高时
            // 不越过 `base`）
            // 视口变高时 base 那一行（不满一屏时最老的那一行、清空的那一行）先跟着输入区往下落，落到顶在最上面为止，多的才垫（网页视口变高时
            // `floor` 跟着退、停在 `base`）。原来一律垫：不满一屏时键盘把内容顶上去了，收起时内容不落回来，最老的那一行停在上面 82 像素（h62）
            // 只在没在跑、不是刚发出去、一轮不是刚结束时这样落，别的照旧全垫（h62 第一次不分，短内容一轮结束时最老的那一行先往下 6～22 像素再回去）
            val idle = !running && !settling && System.nanoTime() >= sentUntil
            val all = if (bp > 0 && dv > 0) dv - g.roundToInt() - back else 0
            // 在跑、刚结束时被顶上去的最老的那一行也只垫到顶上、多的落回（h74：原来全垫，停在上面 5～26 像素 1.5 秒）；照 padGoal 算（同一帧收尾行长高吃掉的不算两次）
            val grow = Reveal.baseGrow(all, bp, if (idle) pad else padGoal)
            if (bp > 0 && (g > 0f || all > 0)) MotionTrace.frame { "G dv=$dv glide=${g.roundToInt()} base b=$basePad bp=$bp own=${own.roundToInt()} p=$pad pg=$padGoal all=$all grow=$grow" }
            val ext = movedTop - hidden - seen - grow
            // 刚清空（[toTop]）：内容没变也对一次账，那一行马上顶上去
            if (abs(ext) >= 0.5f || baseFresh) absorb(ext, view, items)
            baseFresh = false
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

    internal fun busy() = glide != 0f || vel != 0f || abs(bridge) >= 0.5f || scrollAsk != 0f || padGoal != pad || release != null || releaseAt >= 0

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

        /** 一段收完再收空白（miyu-web 等 `fold_ms`）。 */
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
