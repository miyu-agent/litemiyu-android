package io.github.miyu_agent.litemiyu.ui.sheets

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp

/**
 * 「这个会话」面板里上下文的那一条进度条（照 miyu-web `context-pop.js` 的 `.ctx-bar`：8 像素高、两头圆、底色是线的颜色，用了的
 * 那一截是强调色；设了自动压缩线的在那里画一根细竖线，`.ctx-bar-line`）。状态行上的小圆环不变。
 */
@Composable
fun ContextBar(used: Long, window: Long, linePercent: Int?, fill: Color, track: Color, mark: Color, modifier: Modifier = Modifier) {
    val f = ContextFill.of(used, window)
    val line = ContextFill.line(linePercent)
    Canvas(modifier.fillMaxWidth().padding(vertical = 6.dp).height(8.dp).testTag("context_bar")) {
        val r = CornerRadius(size.height / 2, size.height / 2)
        drawRoundRect(track, cornerRadius = r)
        if (f > 0f) drawRoundRect(fill, size = Size(maxOf(size.height, size.width * f), size.height), cornerRadius = r)
        line?.let { drawRect(mark, topLeft = Offset(size.width * it, 0f), size = Size(1.dp.toPx(), size.height)) }
    }
}

/** 进度条的比例（纯函数）。 */
object ContextFill {
    /** 用了的占窗口几成，0～1；窗口不知道的是 0。 */
    fun of(used: Long, window: Long): Float = if (window <= 0) 0f else (used.toFloat() / window).coerceIn(0f, 1f)

    /** 自动压缩线在哪（0～1）；没设的没有。 */
    fun line(percent: Int?): Float? = percent?.takeIf { it in 1..100 }?.let { it / 100f }
}
