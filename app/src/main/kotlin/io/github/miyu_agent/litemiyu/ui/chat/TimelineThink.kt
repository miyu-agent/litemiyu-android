package io.github.miyu_agent.litemiyu.ui.chat

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import io.github.miyu_agent.litemiyu.engine.StepLines
import io.github.miyu_agent.litemiyu.markdown.MarkdownStream
import io.github.miyu_agent.litemiyu.ui.markdown.MarkdownBlock
import io.github.miyu_agent.litemiyu.ui.markdown.blockSpacing
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.min

/**
 * 在想时那一行下面滚着显示的窗口（miyu-web `.tl-window` 和 `steps.js` 的 `roll`、`trim`、`follow`）：最多 [Tl.THINK_ROWS] 行高，显示
 * 思考的末尾；来了新字，每一拍往底下追一截（指数逼近，时间常数 [Tl.ROLL_MS]），一阵阵来的字也是连着滑，不一下跳上去。
 *
 * 只画末尾那一截（[windowStart]：开头隔一阵才往后挪一大截，不是每来一行就挪）；开头挪掉了多高，追的位置就补回多少（miyu-web
 * `trim`），窗口里的字不跳。原来每来一行就从开头去掉一行、位置不补，字一行一行地直接跳上去（项目主人说「一抖一抖的」）。
 * 位移在图层里做，拍子是共用的 [AnimClock]：追的那几拍只改这一块图层的位置，不重组、不重排、不重画字。刚露出来时直接在底。
 * 系统移除了动画时直接到底。字去掉 Markdown 的记号照纯文字画（窗口里每 50 毫秒换一次字，照 Markdown 排太费）。
 */
@Composable
fun ThinkWindow(text: String, color: Color, modifier: Modifier = Modifier) {
    val window = remember { Window() }
    val tail = remember(text) { window.take(text.trim()) }
    val maxPx = with(LocalDensity.current) { (Tl.Think.lineHeight * Tl.THINK_ROWS).toPx() }
    val clock = if (reducedMotion()) null else animClock()
    val roll = remember { Roll() }
    val measurer = rememberTextMeasurer()
    Text(
        tail,
        color = color,
        style = Tl.Think,
        modifier = modifier
            .clipToBounds()
            .layout { m, c ->
                val p = m.measure(c.copy(maxHeight = Constraints.Infinity))
                // 开头挪掉的那几行有多高（同样的宽度、同样的字样，整行挪掉，所以和原来排在上面时一样高），位置补回去
                window.dropped?.let { gone ->
                    window.dropped = null
                    if (gone.isNotEmpty()) roll.shift(measurer.measure(gone, Tl.Think, constraints = Constraints(maxWidth = if (c.hasBoundedWidth) c.maxWidth else p.width)).size.height.toFloat())
                }
                val h = min(p.height.toFloat(), maxPx).toInt()
                val goal = (p.height - h).toFloat()
                layout(p.width, h) {
                    p.placeRelativeWithLayer(0, 0) { translationY = -roll.at(goal, clock?.millis) }
                }
            },
    )
}

/** 窗口画的是思考的哪一截：开头在哪（[windowStart]），刚从开头挪掉的那几行（等排版时量高、把位置补回去）。 */
private class Window {
    private var body = ""
    private var start = -1

    /** 开头刚挪掉的字（去掉了 Markdown 记号、不带末尾的换行）；排版时量完清掉。 */
    var dropped: String? = null

    /** 这一回要画的字。不是接着原来的字（换了一段）时从头算、不补位置。 */
    fun take(text: String): String {
        val from = if (start >= 0 && text.startsWith(body)) start else -1
        val next = windowStart(text, from)
        if (from >= 0 && next > from) dropped = StepLines.plainMarkdown(text.substring(from, next).removeSuffix("\n"))
        body = text
        start = next
        return StepLines.plainMarkdown(text.substring(next))
    }
}

/** 往底下追（指数逼近，时间常数 [Tl.ROLL_MS]）：每一拍在图层的 lambda 里算一次，不是状态，不引起重组。 */
private class Roll {
    private var pos = -1f
    private var last = -1L

    /** 开头挪掉了 [dy] 高：看着的那几行在新的排版里往上挪了这么多，位置跟着挪，看着不动。 */
    fun shift(dy: Float) {
        if (pos >= 0) pos = maxOf(0f, pos - dy)
    }

    /** [now] 是这一拍的时间；为 null（移除了动画）或者刚露出来时直接到底。 */
    fun at(goal: Float, now: Long?): Float {
        if (now == null || pos < 0 || last < 0) {
            pos = goal
        } else {
            pos += (goal - pos) * (1 - exp(-(now - last) / Tl.ROLL_MS))
            if (abs(goal - pos) <= 0.5f) pos = goal
        }
        if (now != null) last = now
        return pos
    }
}

/**
 * 窗口从思考 [text] 的哪个位置画起（miyu-web `rollStart` 加 `trim`）：[from] 是现在的开头（-1 是刚露出来）。从开头到末尾不超过
 * [rows] 的三倍行、不超过 [MAX_CHARS] 个字时不挪；超过了挪到只剩末尾 [rows] 的两倍行（挪在行首），一行特别长的再截到末尾
 * [KEEP_CHARS] 个字。开头隔一阵才挪一次、一次挪一大截，挪掉的高度由窗口补回位置。
 */
internal fun windowStart(text: String, from: Int, rows: Int = Tl.THINK_ROWS): Int {
    if (from in 0..text.length) {
        val lines = text.count('\n', from)
        if (lines < rows * 3 && text.length - from <= MAX_CHARS) return from
    }
    var at = text.length
    for (n in 0 until rows * 2) {
        if (at <= 0) break
        at = text.lastIndexOf('\n', at - 1)
    }
    var start = if (at > 0) at + 1 else 0
    if (text.length - start > KEEP_CHARS) {
        start = text.length - KEEP_CHARS
        // 不劈开表情这类两个 char 的字
        if (start < text.length && Character.isLowSurrogate(text[start])) start++
    }
    return maxOf(start, if (from in 0..text.length) from else 0)
}

private fun String.count(c: Char, from: Int): Int {
    var n = 0
    for (i in from until length) if (this[i] == c) n++
    return n
}

/** 窗口里的字最多多少个才挪开头、挪了以后留多少（一大段不换行的也不整段排）。 */
private const val MAX_CHARS = 2400
private const val KEEP_CHARS = 1600

/**
 * 点开的思考全文（miyu-web `thinkText`，项目主人 2026-10-29 选的「收敛版：同字号、暗色」）：照 Markdown，用回答的同一套画法，
 * 字号缩到时间线的字号（正文 16sp → 13sp，标题跟着缩），颜色都换成思考的颜色。
 */
@Composable
fun ThoughtBody(text: String, color: Color, modifier: Modifier = Modifier) {
    val blocks = remember(text) { MarkdownStream().apply { append(text.trim()) }.blocks() }
    val c = LocalLm.current
    val d = LocalDensity.current
    val muted = remember(c, color) { c.copy(text = color, dim = color, heading = color, code = color) }
    CompositionLocalProvider(LocalLm provides muted, LocalDensity provides Density(d.density, d.fontScale * 13f / 16f)) {
        Column(modifier) {
            for ((k, b) in blocks.withIndex()) {
                val (top, bottom) = blockSpacing(b)
                MarkdownBlock(b, Modifier.padding(top = if (k == 0) 0.dp else top / 2, bottom = bottom / 2))
            }
        }
    }
}

/** 思考收着时接在那一行后面的那一小段：放不下时露末尾、左边淡出（miyu-web `.tl-peek.is-overflow`）。 */
@Composable
fun PeekTail(text: String, color: Color, modifier: Modifier = Modifier) {
    val fade = with(LocalDensity.current) { 24.dp.toPx() }
    val over = remember { mutableStateOf(false) }
    Layout(
        content = { Text(text, color = color, style = Tl.Soft, maxLines = 1, softWrap = false) },
        modifier = modifier
            .clipToBounds()
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithContent {
                drawContent()
                if (over.value) {
                    drawRect(
                        Brush.horizontalGradient(0f to Color.Transparent, 1f to Color.Black, startX = 0f, endX = fade),
                        size = Size(fade, size.height),
                        blendMode = BlendMode.DstIn,
                    )
                }
            },
    ) { ms, c ->
        val p = ms.first().measure(Constraints(maxHeight = c.maxHeight))
        val w = if (c.hasBoundedWidth) min(p.width, c.maxWidth) else p.width
        val o = p.width > w
        if (over.value != o) over.value = o
        layout(w, p.height) { p.placeRelative(if (o) w - p.width else 0, 0) }
    }
}
