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
 * 在想时那一行下面滚着显示的窗口（miyu-web `.tl-window` 和 `steps.js` 的 `roll`、`follow`）：最多 [Tl.THINK_ROWS] 行高，显示思考的
 * 末尾；来了新字，每一帧往底下追一截（指数逼近，时间常数 [Tl.ROLL_MS]），一阵阵来的字也是连着滑，不一下跳上去。
 *
 * 只画末尾那一截（够填满窗口、往上富余一倍）；位移在图层里做，拍子是共用的 [AnimClock]：追的那几拍只改这一块图层的位置，
 * 不重组、不重排、不重画字。刚露出来时直接在底。
 * 系统移除了动画时直接到底。字去掉 Markdown 的记号照纯文字画（窗口里每 50 毫秒换一次字，照 Markdown 排太费）。
 */
@Composable
fun ThinkWindow(text: String, color: Color, modifier: Modifier = Modifier) {
    val tail = remember(text) { windowTail(text) }
    val maxPx = with(LocalDensity.current) { (Tl.Think.lineHeight * Tl.THINK_ROWS).toPx() }
    val clock = if (reducedMotion()) null else animClock()
    val roll = remember { Roll() }
    Text(
        tail,
        color = color,
        style = Tl.Think,
        modifier = modifier
            .clipToBounds()
            .layout { m, c ->
                val p = m.measure(c.copy(maxHeight = Constraints.Infinity))
                val h = min(p.height.toFloat(), maxPx).toInt()
                val goal = (p.height - h).toFloat()
                layout(p.width, h) {
                    p.placeRelativeWithLayer(0, 0) { translationY = -roll.at(goal, clock?.millis) }
                }
            },
    )
}

/** 往底下追（指数逼近，时间常数 [Tl.ROLL_MS]）：每一拍在图层的 lambda 里算一次，不是状态，不引起重组。 */
private class Roll {
    private var pos = -1f
    private var last = -1L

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

/** 窗口里画的那一截：末尾 2 倍行数的行、最多 1600 个字（一大段不换行的也不整段排），去掉 Markdown 的记号。 */
internal fun windowTail(text: String): String {
    val body = text.trim()
    var at = body.length
    for (n in 0 until Tl.THINK_ROWS * 2) {
        if (at <= 0) break
        at = body.lastIndexOf('\n', at - 1)
    }
    var tail = if (at > 0) body.substring(at + 1) else body
    if (tail.length > 1600) tail = tail.substring(tail.length - 1600)
    return StepLines.plainMarkdown(tail)
}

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
