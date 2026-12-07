package io.github.miyu_agent.litemiyu.ui.chat

import androidx.compose.foundation.lazy.LazyListItemInfo
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

// [Follower.measured] 里「跟着最新的、在底下」那一支（文件超过 400 行拆出来的）。

/**
 * 跟着最新的、在底下时这一帧的对账：视口变矮（键盘弹出、输入框上面那一叠长出来）先吃垫的空白，视口变高（键盘收起、那一叠收回去）
 * 先露藏着的、再照规矩垫或者跟着输入区落（docs/02 第十一节第 5、18、19 条），内容自己变了的 [own] 交给 [absorb]。
 * [view] 视口多高、[dv] 这一帧视口变了多少、[l] 键盘还要走多少、[kb] 这一帧视口的变化是不是键盘的、[dd] 那一叠里各样这一次变了多少。
 */
internal fun Follower.followFrame(view: Int, dv: Int, l: Int, kb: Boolean, own: Float, dd: Map<Any, Int>, items: List<LazyListItemInfo>, mid: Float = 0f) {
    // 视口变高的那一截怎么分（垫、跟着输入区落）照这一帧内容自己变以前的样子判：basePad、fitPad 是照这一帧排完的算的，同一帧底下
    // 长出来的已经把最老的那一行顶上去了，再拿它判，长出来的那截就算了两次（判成落、又交给 absorb 藏着再滑上来）。帮手八十五、九十二：
    // 短内容一轮很快结束，键盘最后一截（视口 +97）和回答长出来（+101）在同一帧，你的那句话一帧往下 97 再约 1 秒滑回来
    val bp = Reveal.before(baseRaw, own)
    val fit = fitPad?.plus(own)
    // 同时在长、还没长完的（输入框上面那一叠里在出来的、提问的抽屉）：视口这一帧多出来的不让正文落过它长完以后会顶回来的（第 19 条）
    // 已经垫着的它长的时候先吃掉，只留垫着的不够的那一截（[Reveal.growNeed]）
    val more = Reveal.growNeed(DockMotion.growing(), padGoal)
    // 键盘弹出（视口变矮）：先吃掉垫的空白（内容不动），剩下的跟着输入框走；收起（变高）跟着走
    if (dv < 0 && motion) {
        val use = min(padGoal, -dv)
        padGoal -= use
        bridge += use
        // 吃掉的记下来：它收回去时一轮在跑的只垫回这么多，顶上去的那一截正文落回去（补充一）。键盘在收的时候视口变矮的不是键盘
        // （是跟着键盘长出来的运行状态行、输入框上面那一叠），记在那一叠的账上：原来记在键盘上，下一次键盘收起时多垫回这么多，
        // 正文停在比原来高的地方、下面多空一截（帮手六十二那张表「一轮在跑、键盘」消失后差 -19～-27，帮手八十二逐帧查到）
        // 那一叠的：记在这一次长出来的那一样上（它收回去时才垫回，[DockLedger]），分不出是谁的（输入框多了一行）记在 ateDock
        // 给在长的那一样留着的那一截（[growPad]）不是本来就垫着的空白：它是视口变高时正文本该跟着输入区落回的地方，在长的那一样长出来
        // 吃掉它等于把正文顶上去，不记账（它收回去时正文跟着输入区落回，不垫回）。原来记了：一轮在跑、内容长过一屏、排一句话（那一条长出来、
        // 同时键盘在收）记下吃掉 102，撤回时照账垫回 102，正文停在高一截的地方、底下空 75～104 像素（帮手一百实测、帮手一百一十二查清）
        // 键盘马上要弹出来时先垫着的、本该落回的那一截（[fallPad]）同样不记账：键盘收起时正文落回
        val fell = min(use, fallPad)
        fallPad -= fell
        val held = Reveal.heldFor(use - fell, growPad)
        growPad -= held
        val real = use - fell - held
        if (Reveal.keyboardAte(kb, imeClosing)) ateKb += real else ateDock += DockMotion.ledger.eat(real, dd)
        // 键盘在收（视口在变高）的时候输入框上面那一叠跟着键盘的进度长出来（发出去那一下运行状态行出来）：吃不掉的不往上推正文，
        // 藏到下沿外面（还没滑上来的），由接着变高的视口露出来。同一帧里先排一遍那一叠长了、视口矮了几像素，再排一遍键盘下去了、
        // 视口高了一截；原来矮的那几像素每帧把正文往上推一点、高的那截只抵还没滑上来的，键盘收完时正文被顶上去 50 多像素，之后再落回（h77）
        val rest = Reveal.hide(-dv, use, l, imeClosing, DockMotion.shrinking())
        if (rest > 0) {
            glide += rest
            // 键盘弹出吃不掉、藏着等那一叠收的时候露的（[hiddenKb]）
            if (Reveal.keyboardAte(kb, imeClosing)) hiddenKb += rest
            MotionTrace.frame { "G hide=$rest kb=$hiddenKb" }
        }
    }
    // 视口变高（键盘收起、输入区上面那一叠收回去），看着的不动（同一时刻两件事编成一个：h48 量到列表正往上滑时一叠收回去，
    // 内容先跟着往下沉再接着往上滑）：底下还藏着没滑上来的（glide）先拿它抵，等于藏着的露出来；一轮在跑时剩下的垫成空白
    // （follow.js：视口只往下走、不往回退；发出去那一下键盘收起，你的那句话不先跟着往下、再被第一步推上来），一轮结束照常收
    // 底下还藏着没滑上来的（glide）先拿视口多出来的抵：等于藏着的露出来，看着不动（不满一屏的也一样）
    val g = if (dv > 0 && motion) min(max(glide, 0f), dv.toFloat()) else 0f
    glide -= g
    // 视口这一次变高的照来源分：那一叠这一次收了的那一截是它的，剩下的键盘在动就是键盘的（[Reveal.keyboardRoom]）
    val dockGave = if (dv > 0) min(dv, Reveal.shrunk(dd)) else 0
    // 那一叠收让出来的露了键盘藏着的：等于键盘吃掉了那一叠让出来的空白，记进键盘的账（[Reveal.keyboardTook]）；藏着的自己滑上来了的不算
    hiddenKb = min(hiddenKb, max(glide + g, 0f).roundToInt())
    // 只算那一叠让出来的里本该垫回的那一截（它出来时吃掉的空白，账上有的）：它出来时把正文顶上去的那一截让出来本该落回，拿去露键盘藏着的
    // 等于落回和顶上去在同一帧抵掉，不是键盘吃了空白（内容长过一屏、底下没有空白时撤回排着的话：原来算成键盘吃的，收键盘时多垫 64、底下空一截）
    val took = Reveal.keyboardTook(g.roundToInt(), hiddenKb, min(dockGave, ateDock + DockMotion.ledger.owed(dd)))
    if (took > 0) {
        ateKb += took
        MotionTrace.frame { "G took=$took ak=$ateKb" }
    }
    hiddenKb = (min(hiddenKb, max(glide, 0f).roundToInt()))
    // 一轮在跑时只垫回它出来时吃掉的那么多（同一个来源的：键盘收起垫回键盘吃掉的，提示条收回垫回提示条吃掉的），它出来时
    // 顶上去的那一截正文跟着输入区落回原来的位置（什么都不做就是跟着底边走）。原来一轮在跑时视口变高一律垫成空白（h48 为
    // 发送时键盘收起加的），点掉被系统暂停的提示条以后正文停在被顶上去的地方、下面空着一块（h62 量到一轮在跑时空 304 像素）
    var back = 0
    // 不算在长的那一样时落回多少（[growPad] 照两者的差记：多垫的那一截是给它留的）
    var back0 = 0
    val settling = releaseAt >= 0 || release != null
    if (dv > 0 && motion) {
        val room = dv - g.roundToInt()
        // 键盘让的照键盘的账，那一叠让的照那一叠的账（各自最多垫回它让出来的那么多）
        val kbRoom = Reveal.keyboardRoom(room, kb, dockGave - min(dockGave, g.roundToInt()))
        val dockRoom = room - kbRoom
        val ate = min(ateKb, kbRoom) + min(ateDock + DockMotion.ledger.owed(dd), dockRoom)
        val sending = System.nanoTime() < sentUntil
        back = if (sending || settling || !running) 0 else Reveal.fall(room, ate, bp, padGoal, more)
        back0 = if (sending || settling || !running) 0 else Reveal.fall(room, ate, bp, padGoal, 0)
        // 键盘要弹出来、正在弹出：本该落回的先垫着，键盘弹出吃掉（[fallPad]），不先往下再被顶上去
        if (back > 0 && bp == 0 && Reveal.keyboardIncoming(System.nanoTime() < kbComingUntil, l, ime?.shown() ?: 0, imeClosing)) {
            fallPad += back
            back0 = (back0 - back).coerceAtLeast(0)
            MotionTrace.frame { "G fall-pad=$fallPad (+$back)" }
            back = 0
        }
        ateKb = (ateKb - kbRoom).coerceAtLeast(0)
        ateDock = (ateDock - (dockRoom - DockMotion.ledger.repay(dd))).coerceAtLeast(0)
        if (back > 0 || more > 0) MotionTrace.frame { "G back=$back kb=$kbRoom/$room ate=$ate more=$more" }
    }
    if (dv > 0 && motion && bp == 0) {
        // 一轮刚结束、垫着的还没收完的（很快结束的一轮，键盘还在收）也垫：和那一块一起收，不先跟着键盘往下
        var rest = if (running || settling) dv - g.roundToInt() - back else 0
        // 视口变高以后内容不满一屏了（键盘弹着时多出一屏、收起后放得下）：只垫到最老的那一行顶在最上面为止，多的那一截跟着键盘
        // 往下落到靠上的位置（网页视口变高时 `floor` 跟着退、停在 `base`），和键盘同时停；不然垫着的一轮结束才收，字那时才往下走
        // 一轮刚结束（settling）不这样落：这时收尾行在长、回答可能一次给完，照现在的内容判「放得下」，先落下去、等收尾行长出来
        // 又滑上去（帮手八十二：真机上内容比一屏长一点、一轮结束时正文先往下 26 像素、停 0.33 秒再往上 40）。都垫上，
        // 收起走完以后照最后的样子一起收（第 2 条的 release），放得下的那时再落到靠上的位置
        val rest0 = Reveal.fitRest(if (running || settling) dv - g.roundToInt() - back0 else 0, fit, padGoal, glide, settling, 0)
        rest = Reveal.fitRest(rest, fit, padGoal, glide, settling, more)
        growPad += (rest - rest0).coerceAtLeast(0)
        if (rest > 0) {
            padGoal += rest
            bridge -= rest
            // 空白只有一个主人：在收的停下（发出去那一下 [sent] 叫的收）；一轮在跑时这一块等一轮结束以后一起收，
            // 一轮已经结束的等键盘停了再照一段收起的时长收（键盘每动一帧往后推）
            release = null
            releaseAt = if (running) -1L else System.nanoTime() + (Follower.FOLD_SETTLE_MS * scale).toLong() * 1_000_000L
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
    val grow = Reveal.baseGrow(all, bp, if (idle) pad else padGoal, more)
    val all0 = if (bp > 0 && dv > 0) dv - g.roundToInt() - back0 else 0
    growPad += (grow - Reveal.baseGrow(all0, bp, if (idle) pad else padGoal, 0)).coerceAtLeast(0)
    if (bp > 0 && (g > 0f || all > 0)) MotionTrace.frame { "G dv=$dv glide=${g.roundToInt()} base b=$basePad bp=$bp own=${own.roundToInt()} p=$pad pg=$padGoal all=$all grow=$grow more=$more" }
    val ext = own - grow
    // 留着的不超过垫着的（内容自己长出来先填了、收空白收掉了），在长的都长完了剩下的就是普通的空白
    growPad = if (DockMotion.growing() > 0) growPad.coerceIn(0, padGoal.coerceAtLeast(0)) else 0
    if (growPad > 0) MotionTrace.frame { "G grow-pad=$growPad" }
    // 刚清空（[toTop]）：内容没变也对一次账，那一行马上顶上去
    if (abs(ext) >= 0.5f || baseFresh) absorb(ext, view, items)
    baseFresh = false
    // 长出来的不在最底下（[mid]：最底下那一行以上的行在长，一轮结束时上一轮的收尾行和刚出来的叫醒那一行下面同时……）：填不进垫着的空白、
    // 要藏到下沿外面再滑上来的那一截，当场露（最底下那一行不动，上面的跟着长同向往上）。藏起来等于把它下面的行先推下去、再滑上来
    // （帮手一百：AGENTS3 收尾时叫醒那一行先往下约 150 再往上；docs/02 第十一节第 23 条）
    val now = Reveal.midShown(mid, glide)
    if (now > 0f) {
        glide -= now
        MotionTrace.frame { "G mid=${mid.roundToInt()} show=${now.roundToInt()} glide=${glide.roundToInt()}" }
    }
}
