package io.github.miyu_agent.litemiyu.ui.chat

import io.github.miyu_agent.litemiyu.engine.StepStatus
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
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

/**
 * 思考的全文能不能长按选字：想完了的能（同 miyu-web，拖选思考的字不算点）。还在想的不能：字每 50 毫秒变一次，Compose 的选区在字变了时
 * 整个清掉（同正在长的那一块正文不包选区，ui/chat/MessageList.kt），包了也留不住，反而让长按收不起来。
 */
internal fun thoughtSelectable(status: StepStatus): Boolean = status != StepStatus.RUNNING && status != StepStatus.PENDING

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
 * 在想的那一步那一行后面的窥视（miyu-web `.tl-peek.is-overflow`）：正在想的字的最后一小段（[io.github.miyu_agent.litemiyu.engine.StepLines.peekTail]
 * 只看末尾一截），一行；放不下时露末尾、左边淡出。基线交给那一行对齐（[FirstBaseline]）。[onLaid] 每次量完交回这一格最多多宽、字排出来多宽。
 *
 * 淡出是在字的左边盖一道「页面底色 → 透明」的渐变（时间线没有底色，字下面就是页面的底色），和原来把字画进离屏的图层再用渐变遮（DstIn）
 * 看着一样，但不离屏：离屏的图层每来一段字都要另画一块再合成（帮手八十九，真机上收着的思考每帧更贵）。渐变的画刷照底色和宽度建一次。
 */
@Composable
fun PeekTail(text: String, color: Color, modifier: Modifier = Modifier, onLaid: ((max: Int, width: Int) -> Unit)? = null) {
    val fade = with(LocalDensity.current) { 24.dp.toPx() }
    val bg = MaterialTheme.colorScheme.background
    val veil = remember(bg, fade) { Brush.horizontalGradient(0f to bg, 1f to bg.copy(alpha = 0f), startX = 0f, endX = fade) }
    val over = remember { mutableStateOf(false) }
    Layout(
        content = { Text(text, color = color, style = Tl.Soft, maxLines = 1, softWrap = false) },
        modifier = modifier
            .clipToBounds()
            .drawWithContent {
                drawContent()
                if (over.value) drawRect(veil, size = Size(fade, size.height))
            },
    ) { ms, c ->
        val p = ms.first().measure(Constraints(maxHeight = c.maxHeight))
        val w = if (c.hasBoundedWidth) min(p.width, c.maxWidth) else p.width
        val o = p.width > w
        if (over.value != o) over.value = o
        // 这一格最多多宽、这一段字排出来多宽：窥视照它定下一拍要几个字（[PeekFit]）
        if (c.hasBoundedWidth) onLaid?.invoke(c.maxWidth, p.width)
        layout(w, p.height, mapOf(FirstBaseline to p[FirstBaseline])) { p.placeRelative(if (o) w - p.width else 0, 0) }
    }
}
