package io.github.miyu_agent.litemiyu.ui.chat

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import io.github.miyu_agent.litemiyu.markdown.MarkdownStream
import io.github.miyu_agent.litemiyu.markdown.MdBlock
import io.github.miyu_agent.litemiyu.ui.markdown.MarkdownBlock
import io.github.miyu_agent.litemiyu.ui.markdown.blockSpacing
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm
import kotlin.math.min

/**
 * 点开的思考全文（miyu-web `thinkText`，项目主人 2026-10-29 选的「收敛版：同字号、暗色」）：照 Markdown，用回答的同一套画法，
 * 字号缩到时间线的字号（正文 16sp → 13sp，标题跟着缩），颜色都换成思考的颜色。
 *
 * 正在想的那一步点开着时全文跟着往下长（docs/02 第八节第 1 条，项目主人 2026-12-05）：字只往后加时只把新来的那一截接给同一个
 * [MarkdownStream]（[ThoughtBlocks]），前面的块是同一个对象、不重排；刷新跟着 Engine 交给页面的节奏（每 50 毫秒最多一次）。
 * 不是接着原来的字（换了一步、字被改了）时从头解析。
 */
@Composable
fun ThoughtBody(text: String, color: Color, modifier: Modifier = Modifier) {
    val parse = remember { ThoughtBlocks() }
    val blocks = remember(text) { parse.of(text) }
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

/** 思考的字解析成块：接着原来的字往后加的只解析新来的（[MarkdownStream] 只重解析最后一块），不是的从头来。 */
internal class ThoughtBlocks {
    private var fed = ""
    private var stream = MarkdownStream()

    fun of(text: String): List<MdBlock> {
        val t = text.trimStart()
        if (!t.startsWith(fed)) {
            stream = MarkdownStream()
            fed = ""
        }
        if (t.length > fed.length) stream.append(t.substring(fed.length))
        fed = t
        return stream.blocks()
    }
}

/**
 * 在想的那一步那一行后面的窥视（miyu-web `.tl-peek.is-overflow`）：正在想的字的最后一小段（[io.github.miyu_agent.litemiyu.engine.StepLines.peek]
 * 只看末尾几百个字），一行；放不下时露末尾、左边淡出。基线交给那一行对齐（[FirstBaseline]）。
 */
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
        layout(w, p.height, mapOf(FirstBaseline to p[FirstBaseline])) { p.placeRelative(if (o) w - p.width else 0, 0) }
    }
}
