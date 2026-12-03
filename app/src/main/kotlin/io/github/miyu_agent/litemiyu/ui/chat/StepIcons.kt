package io.github.miyu_agent.litemiyu.ui.chat

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * 一轮下面那一行的两个图标（结束的记号、复制）：24×24 的线条、1.8 粗、圆头（和 [io.github.miyu_agent.litemiyu.ui.LmIcons]
 * 一个风格），颜色由 Icon 的 tint 给。时间线的图标在 [TlIcons]。
 */
object StepIcons {
    private fun icon(name: String, draw: PathBuilder.() -> Unit): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.8f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
                pathBuilder = draw,
            )
        }.build()

    private fun PathBuilder.roundRect(l: Float, t: Float, r: Float, b: Float, rad: Float) {
        moveTo(l + rad, t); lineTo(r - rad, t)
        arcToRelative(rad, rad, 0f, false, true, rad, rad)
        lineTo(r, b - rad)
        arcToRelative(rad, rad, 0f, false, true, -rad, rad)
        lineTo(l + rad, b)
        arcToRelative(rad, rad, 0f, false, true, -rad, -rad)
        lineTo(l, t + rad)
        arcToRelative(rad, rad, 0f, false, true, rad, -rad)
        close()
    }

    /** 一轮结束的记号（终端的「⊡」）。 */
    val TurnEnd = icon("turn_end") {
        roundRect(4f, 4f, 20f, 20f, 3.5f)
        moveTo(12f, 12f); lineTo(12.01f, 12f)
    }

    /** 复制。 */
    val Copy = icon("copy") {
        roundRect(8.5f, 8.5f, 20f, 20f, 2.5f)
        moveTo(5.5f, 15.5f)
        lineTo(5f, 15.5f)
        arcToRelative(1.5f, 1.5f, 0f, false, true, -1.5f, -1.5f)
        lineTo(3.5f, 5f)
        arcToRelative(1.5f, 1.5f, 0f, false, true, 1.5f, -1.5f)
        lineTo(14f, 3.5f)
        arcToRelative(1.5f, 1.5f, 0f, false, true, 1.5f, 1.5f)
        lineTo(15.5f, 5.5f)
    }
}
