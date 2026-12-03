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
 * 3. **正文长过视口停住**（[reply]）：在写的那段正文的第一行顶到视口最上面（留 [pinMarginPx]：顶上钉着的那句话的高）就不再跟，人从头往下读；停住以后上面
 *    变短它也钉着；开始下一步（[stepped]）回到最底下接着跟；一段只停一次，人滚过的不动。
 * 4. 点开、收起：被点的那一行留在原地（[Pinner]；这一段时间不对账，[pinFor]）。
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
    internal var baseFresh = false
    internal var lastView = 0
    internal var release: Release? = null
    internal var releaseAt = -1L
    internal var pinUntil = 0L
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
    internal var dispatching = false
    internal var keepTop: Pair<Any, Float>? = null
    internal var remeasured = false

    internal val wake = Channel<Unit>(Channel.CONFLATED)

    internal class Release(val from: Int, val start: Long)


    /** 修饰列表：上面多排 [extendPx]、往上挪回去，图层的位移是 [shown]；排完版对账。 */
    fun modifier(): Modifier = Modifier.layout { m, c ->
        val h = if (c.hasBoundedHeight) c.maxHeight else 0
        val p = m.measure(Constraints(c.minWidth, c.maxWidth, h + extendPx, h + extendPx))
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
        // 清空过的：那一行在视口里时，底下至少垫到它顶在最上面（收空白不越过它，miyu-web `release` 的 `base`）
        basePad = baseKey?.let { k -> items.firstOrNull { it.key == k } }?.let { max(0f, view - marginPx - it.edge() + pad).roundToInt() } ?: 0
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
            land(items, view)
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
            // 视口变高（键盘收起、输入区上面那一叠收回去），看着的不动（同一时刻两件事编成一个：h48 量到列表正往上滑时一叠收回去，
            // 内容先跟着往下沉再接着往上滑）：底下还藏着没滑上来的（glide）先拿它抵，等于藏着的露出来；一轮在跑时剩下的垫成空白
            // （follow.js：视口只往下走、不往回退；发出去那一下键盘收起，你的那句话不先跟着往下、再被第一步推上来），一轮结束照常收
            if (dv > 0 && motion && basePad == 0) {
                val g = min(max(glide, 0f), dv.toFloat())
                glide -= g
                // 一轮刚结束、垫着的还没收完的（很快结束的一轮，键盘还在收）也垫：和那一块一起收，不先跟着键盘往下
                val settling = releaseAt >= 0 || release != null
                val rest = if (running || settling) dv - g.roundToInt() else 0
                if (rest > 0) {
                    padGoal += rest
                    bridge -= rest
                    // 空白只有一个主人：在收的停下（发出去那一下 [sent] 叫的收）；一轮在跑时这一块等一轮结束以后一起收，
                    // 一轮已经结束的等键盘停了再照一段收起的时长收（键盘每动一帧往后推）
                    release = null
                    releaseAt = if (running) -1L else System.nanoTime() + (FOLD_SETTLE_MS * scale).toLong() * 1_000_000L
                }
                if (g > 0f || rest > 0) MotionTrace.frame("G dv=$dv glide=${g.roundToInt()} pad=$rest")
            }
            // 清空过的那一行还顶在上面（底下垫着）：视口变高（键盘收起）也不往下走，多出来的垫上（miyu-web `anchor` 里视口变高时
            // 不越过 `base`）
            val grow = if (basePad > 0 && dv > 0) dv else 0
            val ext = movedTop - hidden - seen - grow
            // 刚清空（[toTop]）：内容没变也对一次账，那一行马上顶上去
            if (abs(ext) >= 0.5f || baseFresh) absorb(ext, view, items)
            baseFresh = false
        } else {
            // 钉着：看着的那几行不动（最底下看得见的那一行的上沿），键盘弹出、收起也一样
            val ext = (movedLow ?: movedTop) - hidden - seen - dv
            if (abs(ext) >= 0.5f) {
                MotionTrace.frame("h low=${movedLow?.roundToInt()} top=${movedTop.roundToInt()} hidden=${hidden.roundToInt()} seen=${seen.roundToInt()} dv=$dv key=$lowKey")
                hold(ext)
            }
        }
        land(items, view)
        write()
        if (busy()) wake.trySend(Unit)
    }

    /**
     * 重发的那一句（[arriving]）排出来了：这一帧就把它放到记下的位置（[kept]）。差的那一截换成底下垫的空白（要往上的垫高，要往下的收矮，
     * 最多收到 0），这一帧先用位移补上、看着已经在那里，下一帧排版换过去；还没滑完的一起算进来，不再滑。
     */
    internal fun land(items: List<LazyListItemInfo>, view: Int) {
        val want = kept ?: return
        val key = arriving ?: return
        val row = items.firstOrNull { it.key == key } ?: return
        kept = null
        arriving = null
        if (!motion) return
        bridge += glide
        glide = 0f
        vel = 0f
        val top = view - row.edge() + bridge
        val d = top - want
        val grow = if (d > 0) d else max(d, -padGoal.toFloat())
        padGoal += grow.roundToInt()
        bridge -= grow
        MotionTrace.frame("K land key=$key top=${top.roundToInt()} want=${want.roundToInt()} grow=${grow.roundToInt()}")
    }

    /**
     * 跟着最新的时底下变了 [ext]（正的是变高）：换成网页的坐标（内容的上沿是 0，往下为正）问 [Anchor.anchorAt]、[Anchor.pinAt]。
     * 内容的高当成很大（只看差）。
     */
    internal fun absorb(ext: Float, view: Int, items: List<LazyListItemInfo>) {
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
        // 一段在收（[folding]）：看着的照算好的曲线走（foldShown）；底下同时新来的字比垫的多，排版照旧贴着底（不离开底），多出来的
        // 那一截先藏在视口下面（还没滑的，收完才滑上来，miyu-web「收的时候新来的字接在下面，不管它，收完照常跟」）
        val foldShown = foldTarget(floor, at.top, view, ext)
        val folding = foldShown != null
        if (foldShown != null) target = max(foldShown, natural - view)
        var pinNow = false
        val r = reply
        if (r != null && r.second && r.first !in pinned) {
            val start = items.firstOrNull { it.key == r.first }?.let { natural - (it.edge() - padLayout) }
            // 照「贴底时视口在哪」判断长没长过视口（不算垫着的空白）：一段收起留下的空白不让一段放得下的正文停住
            // （h37 实测：放得下的回答停住以后，一轮结束底下留着一截空白、露着「回到底部」）
            val p = Anchor.pinAt(natural - view, start, pinMarginPx)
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
        // 收着的时候照算好的曲线直接放（[foldTarget]），不滑；藏在下面的那一截记成还没滑的，收完才走（[frame]）
        val g = if (foldShown != null) target - foldShown else move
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
    internal fun hold(ext: Float) {
        if (motion) bridge += ext
        scrollAsk += ext
        MotionTrace.frame("H ext=${ext.roundToInt()} bridge=${bridge.roundToInt()} ask=${scrollAsk.roundToInt()}")
    }

    internal fun write() {
        val y = glide + bridge
        if (shown.floatValue != y) shown.floatValue = y
    }

    internal fun busy() = glide != 0f || vel != 0f || abs(bridge) >= 0.5f || scrollAsk != 0f || padGoal != pad || release != null || releaseAt >= 0

    /** 一轮开始、结束：结束以后等收起走完，垫的空白收掉（`release`）。 */
    fun turn(running: Boolean) {
        if (this.running == running) return
        this.running = running
        releaseAt = if (running) -1L else System.nanoTime() + (FOLD_SETTLE_MS * scale).toLong() * 1_000_000L
        wake.trySend(Unit)
    }

    /**
     * 一段时间线自己收起来了（开口、一轮结束），这一段净变矮 [gonePx]（收掉的步骤减去长出来的摘要那一行）：照收完以后的样子一开始就
     * 算好上面的内容要往下走多少（垫的空白最多垫到最新的底边在视口四成处，多出来的才往下走），和收起的动画同时开始、同样长、同一条曲线
     * 走过去（miyu-web `folding`、`foldTop`），不先垫满了再突然追着收起走。收到一半又收一段的从当时走到的地方接着算。
     */
    fun folding(gonePx: Float) {
        if (!follow || !motion) return
        val now = System.nanoTime()
        val prev = fold
        val left = prev?.left() ?: 0f
        fold = FoldPlan(now, now + (Tl.FOLD_MS * scale).toLong() * 1_000_000L, gonePx, left)
    }

    /**
     * 收着的这一帧视口该在哪（网页的坐标，[absorb] 里跟着最新的时）：[floor] 是上面的内容不动时的位置，[keep] 是 [Anchor.anchorAt] 照
     * 「最新的底边最多退到四成」给的。收完了、没在收的交回 null。往下走的只照曲线走，收的时候底下新来的字不追（收完照常跟）；
     * 不把垫的空白走成负的（底下同时长出来的比估的多）。
     */
    internal fun foldTarget(floor: Float, keep: Float, view: Int, ext: Float): Float? {
        val f = fold ?: return null
        // 上面的内容不动时底下要垫多少（负的是最新的内容还有这么多藏在视口下面、没滑上来）
        val step = f.step(System.nanoTime(), floor + view - LARGE, view, ext, KEEP)
        if (step == null) {
            fold = null
            return null
        }
        val target = min(keep, floor - step)
        f.done += floor - target
        MotionTrace.frame("FOLD move=${f.move.roundToInt()} done=${f.done.roundToInt()}")
        return target
    }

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
