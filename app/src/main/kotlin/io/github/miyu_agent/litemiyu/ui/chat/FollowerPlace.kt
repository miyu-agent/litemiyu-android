package io.github.miyu_agent.litemiyu.ui.chat

import androidx.compose.foundation.lazy.LazyListItemInfo
import androidx.compose.foundation.lazy.LazyListLayoutInfo
import kotlin.math.max
import kotlin.math.roundToInt

// [Follower] 对账时放位置的几样（文件超过 400 行拆出来的）：跟着最新的时停在哪、「base」的那一行、重发的那一句落回原位。

/**
 * 跟着最新的时底下变了 [ext]（正的是变高）：换成网页的坐标（内容的上沿是 0，往下为正）问 [Anchor.anchorAt]、[Anchor.pinAt]。
 * 内容的高当成很大（只看差）。
 */
internal fun Follower.absorb(ext: Float, view: Int, items: List<LazyListItemInfo>) {
    if (!motion) {
        // 直接到位；不满一屏的照旧靠上（垫到 basePad），这一帧用位移补上，不先贴底画一帧
        glide = 0f
        vel = 0f
        bridge += (pad - basePad).toFloat()
        padGoal = basePad
        return
    }
    // 垫空白那一行至少 1 像素：那 1 像素算在内容里
    val padLayout = pad
    // 内容的高一律当成很大：网页的列表从上往下排，不够一屏的停在顶上；这里倒着排，不够一屏的贴着底，「停在顶上」的规矩用不上
    val natural = Follower.LARGE
    // 视口的上沿在内容里多深：照看着的算（缓着的时候内容变矮，停在真到的地方），是内容变了以前的那个位置
    val seenBottom = view - padLayout + glide + bridge
    val floor = natural - seenBottom - ext
    val base = baseTop?.let { natural - it } ?: 0f
    val at = Anchor.anchorAt(floor, view.toFloat(), natural, view * (1 - Follower.KEEP), base)
    var target = at.top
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
    // target - floor 是要慢慢走的
    val layoutTop = natural + pad - view
    val g = target - floor
    glide = g.coerceIn(-view.toFloat(), extendPx.toFloat())
    // 滑不下的（超过上面多排的那一截）直接到
    bridge = layoutTop - target + (g - glide)
    // 没在跑的时候底下变矮了（原地重放接回来的内容短一截：换语言重起核心、恢复撤回以后）：没有接下来的字来填，垫上的空白当场照
    // `release` 收掉（第十一节第 2 条）；不然它一直垫到下一轮，正文停在比底高一截的地方（协调者真机上换语言后空约 730 像素）。
    // 一轮刚结束在收的、重做和编辑记着位置的（[keep]）、刚发出去的不在这里管
    val idleShrink = goal > padGoal && !running && release == null && releaseAt < 0 && kept == null && System.nanoTime() >= sentUntil
    padGoal = goal
    if (idleShrink) {
        releaseAt = System.nanoTime()
        MotionTrace.frame { "D idle release pad=$goal" }
    }
    if (away > 0f) scrollAsk += away
    if (pinNow && r != null) {
        follow = false
        forgetPushed()
        pinKey = r.first
        pinned += r.first
        MotionTrace.frame { "P pin reply=${r.first} away=${away.roundToInt()}" }
    }
    MotionTrace.frame { "D ext=${ext.roundToInt()} floor=${(floor - natural).roundToInt()} top=${(target - natural).roundToInt()} base=${(base - natural).roundToInt()} pad=$goal glide=${glide.roundToInt()}" }
}

/**
 * 「base」的那一行：清空的那一行（留 [marginPx]）、列表最上面的那一行（最老的，留列表上下的边距：滚到顶时它就在这里）。在视口里的
 * 定下 [basePad]（底下至少垫多高它才顶在最上面）和 [baseTop]（离内容的底多高，[absorb] 换成网页的坐标），两个取深的。
 */
internal fun Follower.topRows(info: LazyListLayoutInfo, view: Int) {
    var need = 0f
    var raw: Float? = null
    var top: Float? = null
    fun take(it: LazyListItemInfo, margin: Float) {
        val p = Anchor.topPad(view.toFloat(), margin, it.edge(), pad.toFloat())
        val r = view - margin - it.edge() + pad
        raw = raw?.let { max(it, r) } ?: r
        // 离内容的底（垫着的空白上沿）多高，再加上要留的边：网页坐标里视口上沿最浅停到 natural - 这个数
        val h = it.edge() - pad + margin
        if (p >= need) need = p
        val t = top
        if (t == null || h < t) top = h
    }
    val items = info.visibleItemsInfo
    baseKey?.let { k -> items.firstOrNull { it.key == k } }?.let { take(it, marginPx) }
    val last = info.totalItemsCount - 1
    val first = items.firstOrNull { it.index == last && it.key != Follower.PAD_KEY }
    val margin = (info.beforeContentPadding + info.afterContentPadding - extendPx).toFloat()
    first?.let { take(it, margin) }
    fitPad = first?.let { view - margin - it.edge() + pad }
    basePad = need.roundToInt()
    baseRaw = raw
    baseTop = top
}

/**
 * 重发的那一句（[arriving]）排出来了：这一帧就把它放到记下的位置（[kept]）。差的那一截换成底下垫的空白（要往上的垫高，要往下的收矮，
 * 最多收到 0），这一帧先用位移补上、看着已经在那里，下一帧排版换过去；还没滑完的一起算进来，不再滑。
 */
internal fun Follower.land(items: List<LazyListItemInfo>, view: Int) {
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
    MotionTrace.frame { "K land key=$key top=${top.roundToInt()} want=${want.roundToInt()} grow=${grow.roundToInt()}" }
}
