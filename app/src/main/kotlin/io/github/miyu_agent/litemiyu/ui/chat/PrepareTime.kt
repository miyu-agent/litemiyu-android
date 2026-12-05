package io.github.miyu_agent.litemiyu.ui.chat

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import io.github.miyu_agent.litemiyu.engine.Step

/**
 * 「准备写入 · 3.4s」的用时（miyu-web `is-preparing`：一位小数，和名字同一种字、同一个颜色）。一位小数一秒要变十次：不重组，
 * 字在画的那一步照共用的表（[AnimClock]，每秒 20 拍）写；占的宽照「00.0s」量好，不跟着数字左右挪。系统移除了动画时一秒换一次。
 */
@Composable
fun RowScope.PrepareTime(step: Step, color: Color, slot: io.github.miyu_agent.litemiyu.ui.LineSlot, modifier: Modifier = Modifier) {
    if (!step.timed) return
    Sep(color, slot)
    val measurer = rememberTextMeasurer()
    val style = Tl.Name
    val width = remember(measurer) { measurer.measure(TEMPLATE, style).size.width }
    val clock = if (reducedMotion()) null else animClock()
    val dp = with(LocalDensity.current) { width.toDp() }
    if (clock == null) {
        Ticking(step.startedAt, TlTime::thought, style, color, modifier)
        return
    }
    // 字画在「撑出一行字的高」的那一格的同一处（顶上），基线和那一格的字一样，那一行照它对齐
    Box(
        modifier
            .width(dp)
            .drawWithContent {
                // 读一下表：每一拍重画这一小块；时刻照墙上时间（表的时间是帧的时间，和开始的时刻不是一种钟）
                if (clock.millis < 0) return@drawWithContent
                val text = TlTime.thought(System.currentTimeMillis() - step.startedAt)
                val laid = measurer.measure(text, style)
                drawText(laid, color, topLeft = androidx.compose.ui.geometry.Offset.Zero)
            },
    ) {
        // 撑出一行字的高
        androidx.compose.material3.Text(" ", style = style)
    }
}

private const val TEMPLATE = "00.0s"
