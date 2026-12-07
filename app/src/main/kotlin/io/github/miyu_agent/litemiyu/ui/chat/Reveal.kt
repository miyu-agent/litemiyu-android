package io.github.miyu_agent.litemiyu.ui.chat

import kotlin.math.roundToInt

/**
 * 视口变高的那几帧只露、不推（docs/02 第十一节第 19 条，[Follower] 用；纯函数，JVM 测试守着）。
 *
 * 键盘在收、输入框上面那一叠在收时，列表的视口一帧一帧变高：底下还没滑上来的（[Follower.glide]，藏在下沿外面的）只由视口多出来的那截
 * 露出来，不照键盘的进度缩、不自己滑；这几帧里底下发生的别的变化（跟着键盘长出来的运行状态行、收尾行长出来的那截）也只改藏着多少，
 * 正文不动。视口不再变高以后还藏着的才滑上来：等于「放不放得下」照变完以后的视口判。
 */
/** 键盘露着的高变了以后，多久以内视口的变化还算键盘的（毫秒，乘动画时长系数，至少 1 倍；视口比键盘晚一帧，负载高时一帧上百毫秒）。 */
internal const val IME_LAG_MS = 400L

object Reveal {
    /**
     * 键盘在动的这一帧还没滑上来的（[glide]）怎么变：键盘在弹出（[closing] 为假，这一帧视口没变高）照键盘的进度缩，和键盘同时停
     * （[left0] 是上一帧还要走的，[left] 是这一帧还要走的）；键盘在收的不动（由视口多出来的抵，[Follower.measured] 的 base 那一段）。
     * 键盘往哪走照键盘自己的方向，不照这一帧视口变没变：视口比键盘晚一帧，键盘最后一截低于输入框那一行时视口不动。
     */
    fun keyboardGlide(glide: Float, left0: Int, left: Int, dv: Int, closing: Boolean): Float {
        if (left0 <= 0 || glide == 0f || dv > 0 || closing) return glide
        val g = if (left > 0) glide * (left.toFloat() / left0).coerceAtMost(1f) else 0f
        return if (kotlin.math.abs(g) < 0.5f) 0f else g
    }

    /**
     * 视口这一次矮了 [shrink]（输入框上面那一叠长出来、输入框多了一行），垫的空白吃掉了 [ate]：剩下的要藏到下沿外面多少（加进还没滑上来的）。
     * 放不放得下照变完以后的视口判：键盘在收（[keyboardLeft] 大于 0 且 [closing]）时全藏；那一叠里同时有在收的（[dockShrinking]：
     * 收完还要让出来的像素）时藏到它为止，它收的时候视口变高、藏着的露出来；都没有的照第 18 条把正文顶上去。原来只认键盘：撤回排着的话时
     * 字回到输入框、输入框当场多一行，正文被一帧顶上去 69 像素，那一条接着收、正文又落回来（帮手八十二量到连着撤三条先上 138 再下）。
     */
    fun hide(shrink: Int, ate: Int, keyboardLeft: Int, closing: Boolean, dockShrinking: Int = 0): Int {
        val rest = (shrink - ate).coerceAtLeast(0)
        return if (keyboardLeft > 0 && closing) rest else minOf(rest, dockShrinking.coerceAtLeast(0))
    }

    /**
     * 视口变矮、吃掉的垫的空白记在谁的账上：键盘在弹出（[kb] 且不在收）的是键盘吃的，收起时垫回；键盘在收的时候视口还变矮，是跟着键盘长出来的
     * 那一叠（运行状态行、排着的话），记在那一叠的账上，等它收回去时垫回。
     */
    fun keyboardAte(kb: Boolean, closing: Boolean): Boolean = kb && !closing

    /**
     * 视口变高、垫回去或者落回去的照谁的账：键盘在收（[kb] 且 [closing]）的是键盘的，照它吃掉的垫回；键盘在弹出的时候视口还变高，是同时在收的
     * 那一叠（撤回排着的话：字回到输入框、键盘弹出、那一条收），照那一叠的账。原来键盘一动就算键盘的：键盘弹出时吃掉的还是 0，那一条收让出来的
     * 全当成「顶上去的」让正文跟着落，正文停在比原来低的地方（帮手九十二：一轮在跑时撤回排着的话、再收起键盘，正文低了 43 像素）。
     */
    fun keyboardGave(kb: Boolean, closing: Boolean): Boolean = kb && closing

    /**
     * 视口变高、要垫成空白的 [rest] 里，内容放得下了（[fitPad]：最老的那一行顶在最上面要垫多高）的只垫到那里，多的跟着输入区落到靠上的位置；
     * 一轮刚结束（[settling]）不这样落：收尾行在长、回答可能一次给完，照现在的内容判「放得下」会先落、再被长出来的顶回去，都垫上等 release 一起收。
     */
    fun fitRest(rest: Int, fitPad: Float?, padGoal: Int, glide: Float, settling: Boolean, growing: Int = 0): Int {
        if (settling || fitPad == null) return rest
        return minOf(rest, maxOf(kotlin.math.max(0f, fitPad - padGoal + glide).roundToInt(), growing))
    }

    /**
     * 视口变高的那一截照这一帧内容自己变以前判：base 那一行（最老的、清空的）顶在最上面底下要垫多高（[raw]，照这一帧排完的算、不夹到 0；
     * 没有在视口里的是 null）加回这一帧底下自己变了的 [own]（长出来的把它顶上去了 [own] 那么多），夹到 0。同一帧的内容变化交给
     * [Follower.absorb] 照规矩分（它自己也不越过 base），不在这里再算一次。
     */
    fun before(raw: Float?, own: Float): Int = raw?.let { kotlin.math.max(0f, it + own).roundToInt() } ?: 0

    /**
     * 最老的那一行在视口里（[base] 大于 0）、视口变高了 [all]：垫多少（到它顶在最上面为止，[pad] 是现在垫的），多的跟着输入区落；
     * 同时有在长的（[growing]，见 [fall]）至少垫它那么多。
     */
    fun baseGrow(all: Int, base: Int, pad: Int, growing: Int = 0): Int = minOf(all, maxOf((base - pad).coerceAtLeast(0), growing))

    /**
     * 在长、还没长完的（[DockMotion.growing]）还要先垫着多少：它长出来时先吃底下已经垫着的 [padGoal]，只有垫着的不够的那一截要新垫。
     * 原来每一帧都照「它还差多少」整个再留一遍，它长的那一截又和视口变高在同一帧里抵掉了、没有一帧让垫着的被吃掉，留下的空白越攒越多：
     * 一轮在跑、内容长过一屏、排一句话（那一条长出来的同时键盘在收），撤回以后底下空着约 100 像素、正文停在高一截的地方，
     * MA-7 时是 0（帮手一百 2026-12-06 实测，ME-3 带来的）。[fall]、[baseGrow]、[fitRest] 的 growing 都传它。
     */
    fun growNeed(growing: Int, padGoal: Int): Int = (growing - padGoal.coerceAtLeast(0)).coerceAtLeast(0)

    /**
     * 视口变矮吃掉的 [use] 里有多少是给在长的那一样留着的（[Follower.growPad]：上面 [fall]、[baseGrow]、[fitRest] 因为它多垫的）。留着的那一截
     * 不是本来就垫着的空白，是正文本该跟着输入区落回去的地方：在长的那一样吃掉它等于把正文顶上去，不记在谁的账上，它收回去时正文跟着输入区
     * 落回（第 18 条），不垫回。原来记了账：一轮在跑、内容长过一屏、排一句话（那一条长出来的同时键盘在收），那一条记下吃掉 102，撤回时照账
     * 垫回，底下空 75～104 像素（帮手一百实测，ME-3 带来的；MA-7 时没有留着的这一截，正文先落、再被那一条顶上去，账上是 0）。
     */
    fun heldFor(use: Int, reserved: Int): Int = minOf(use.coerceAtLeast(0), reserved.coerceAtLeast(0))

    /**
     * 不在最底下的一行在长（[mid]：最底下那一行以上长出来的，像素）、跟着最新的时：[Follower.absorb] 算完还要藏到下沿外面、再滑上来的 [glide]
     * 里，这一截当场露（第十一节第 23 条）：最底下那一行不动，上面的跟着长同向往上，不把它下面的行先推下去、再滑回来。最底下那一行自己在长、
     * 底下新来一行的（流式的字、新的一步）照第 2 条藏着滑上来；长出来的先填垫着的空白（不满一屏靠上，底下的行往空白里走，不回头）。
     */
    /**
     * 最底下那一行（上一帧也在的、最低的那一行）以上长出来多少：最上面那一行挪了 [movedTop]，最底下那一行挪了 [movedLow]（倒着排，从视口下沿量：
     * 最底下那一行自己长、底下新来一行，两者一起挪；它以上的行在长，只有最上面那一行挪）。没有可比的最底下那一行是 0。
     * 两者之间新插进来的行（上一帧没有的，[inserted] 是它们的高）不算：它们是新来的内容，照第 2 条藏着滑上来。原来算进去：七个子代理做完、
     * 主代理接着出新的一轮，叫醒那一行一直在最底下，新的几行（648 像素）插在它上面，被当成「中间的行在长」一帧整个露出来，正文一帧跳 649～960
     * 像素（帮手一百二十九实测 AGENTS7，main 上 glide 最多一帧 68～129）。
     */
    fun midOf(movedTop: Float, movedLow: Float?, inserted: Float = 0f): Float = movedLow?.let { (movedTop - it - inserted).coerceAtLeast(0f) } ?: 0f

    fun midShown(mid: Float, glide: Float): Float = if (mid >= 0.5f && glide > 0f) minOf(mid, glide) else 0f

    /**
     * 收垫着的空白（`release`）能不能开始：输入框上面那一叠没有在收的（[shrinking]）、在长的（[growing]），键盘也停了（[keyboardLeft]）。
     * 它们在变的时候视口一帧一帧变，同一刻垫的空白收下去正文就先往下、再被接着长出来的顶回去（第十一节第 2、19 条：同时的几件事编成一件）。
     */
    fun settledForRelease(shrinking: Int, growing: Int, keyboardLeft: Int): Boolean = shrinking <= 0 && growing <= 0 && keyboardLeft <= 0

    /**
     * 这一帧视口的变化算不算键盘的：键盘露着的高这一次对账时变了（[now]），或者变了以后视口还没变过、离那一刻不久（[pending]）。视口比键盘晚一帧：
     * 负载高时键盘不走动画、一帧就没了（露着的 934 → 0），视口下一帧才变高 694，那一帧键盘已经不动了，原来整个记成那一叠的、账上没有，
     * 正文跟着输入区一下往下 560（帮手一百一十八实测，main 上就有）。
     */
    fun keyboardMoved(now: Boolean, pending: Boolean): Boolean = now || pending

    /** 输入框上面那一叠这一次收了多少（[DockLedger.step] 交回的各样的变化里变矮的加起来）。 */
    fun shrunk(d: Map<Any, Int>): Int = d.values.sumOf { if (it < 0) -it else 0 }

    /**
     * 视口这一次变高的 [room] 里算键盘让出来的有多少（第 18 条「视口的变化记在谁的账上照来源分」）：那一叠这一次收了 [dockShrunk] 的那一截是
     * 那一叠的（照它的账垫回或者落回），剩下的键盘在动（[kb]）就是键盘的，键盘不在动的是那一叠的（输入框少了一行）。原来照键盘的方向整个分：
     * 键盘在收就全算键盘的、在弹出就全算那一叠的。两种都错过：上一次收键盘的最后 1 像素晚到、和撤回排着的话那一条收的头一帧在同一帧，那一条让的
     * 3～12 像素被当成键盘让的，键盘账上是 0，正文先往下几像素、再被接着弹出的键盘顶上去；键盘弹出途中视口高了 2 像素（那一叠没有在收的），
     * 被当成那一叠的、账上 0，正文往下 2、下一帧又往上（帮手一百一十八逐帧查到）。
     */
    fun keyboardRoom(room: Int, kb: Boolean, dockShrunk: Int): Int = if (!kb) 0 else (room - dockShrunk.coerceAtLeast(0)).coerceIn(0, room.coerceAtLeast(0))

    /**
     * 那一叠收让出来的这一帧露出藏着的 [shown] 里有多少算键盘吃掉的（[Follower.hiddenKb]：键盘弹出时吃不掉、藏起来等它露的 [hiddenKb]，最多是这一帧
     * 那一叠让出来的里本该垫回的 [dockOwed]：它出来时吃掉、账上记着的空白；它出来时顶上去的那一截让出来本该落回，拿去露藏着的是落回和顶上去抵掉，
     * 不是键盘吃了空白）。撤回排着的话：键盘弹出、那一条同时收，键盘吃不掉的一截先藏着，那一条收让出来的拿去露它、不先垫成空白再让键盘吃，
     * 这一截原来不进键盘的账，收键盘时少垫回这么多、多落这么多（帮手一百一十八：正文停在比原来低 19～23 像素的地方）。
     */
    fun keyboardTook(shown: Int, hiddenKb: Int, dockOwed: Int): Int = minOf(shown, hiddenKb, dockOwed).coerceAtLeast(0)

    /**
     * 键盘要弹出来、还没开始动（[coming]：字放回了输入框，[keyboardLeft]、[keyboardShown] 都是 0），或者正在弹出（还要走、不在收）：这时视口变高
     * 本该让正文跟着输入区落回的那一截先垫着（[Follower.fallPad]），键盘弹出先吃它、不记账，正文不先往下、再被键盘顶上去。帮手一百一十八：一轮在跑、
     * 内容长过一屏、撤回排着的话，那一条先开始收、键盘过了约 10 帧才动，正文先跟着往下 62 像素、再被键盘顶上去（MS-2 让那一条让出来的照规矩落回以后才露出来；
     * 原来它被记成垫着的空白，不落，最后底下空 93）。
     */
    fun keyboardIncoming(coming: Boolean, keyboardLeft: Int, keyboardShown: Int, closing: Boolean): Boolean =
        (coming && keyboardLeft <= 0 && keyboardShown <= 0) || (keyboardLeft > 0 && !closing)

    /** 这一帧视口在变高（[dv] 大于 0，或者键盘在收）：下一帧还没滑上来的不自己滑。 */
    fun growing(dv: Int, keyboardLeft: Int, closing: Boolean): Boolean = dv > 0 || (keyboardLeft > 0 && closing)

    /**
     * 一轮在跑、视口变高了 [room]（输入框上面那一叠收回去：子代理状态行没了、提示条点掉）时正文跟着输入区落回多少（第 18 条：只垫回它出来时
     * 吃掉的 [ate]，顶上去的那一截落回）。最老的那一行在视口里（[basePad] 大于 0：底下至少垫到它顶在最上面）时落回不越过它：落到它顶在最上面为止，
     * 多的垫上（[padGoal] 是现在要垫的）。原来不管它，子代理状态行整块没了的那一帧正文跟着往下掉 168 像素、掉到最老的那一行下面空出 172 像素，
     * 下一轮来了新内容又一帧跳回去（帮手七十七逐帧量到）。
     * 同时有在长、还没长完的（[growing]：输入框上面那一叠里在出来的一样、在换上来的提问的抽屉，[DockMotion.growing]）：落回的不超过视口变完以后
     * 真空出来的，它长完还要吃掉的那么多先垫着、等它长的时候吃掉（第 19 条「放不放得下照变完以后的视口判」的另一半）。原来照这一帧落、它接着长
     * 又把正文顶回去（帮手九十二、九十七：键盘开着时提问的抽屉出来，键盘收的那几帧正文往下 29、抽屉接着长又往上 28）。
     */
    fun fall(room: Int, ate: Int, basePad: Int, padGoal: Int, growing: Int = 0): Int {
        val back = (room - ate - growing).coerceAtLeast(0)
        if (basePad <= 0) return back
        return minOf(back, (room - (basePad - padGoal)).coerceAtLeast(0))
    }
}
