package io.github.miyu_agent.litemiyu.ui.chat

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.addPathNodes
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

    /**
     * 一轮结束的记号：终端的 `▣`（U+25A3，方框里一个实心的小方块；`layout.json` 的 `done_icon`，2026-11-20 项目主人定）。
     * 外面一圈线框，里面一块实心的小方块，比例照这个字形（小方块约占框的四成多）。
     */
    val TurnEnd = ImageVector.Builder("turn_end", 24.dp, 24.dp, 24f, 24f).apply {
        path(stroke = SolidColor(Color.Black), strokeLineWidth = 1.8f, strokeLineJoin = StrokeJoin.Round) {
            roundRect(4f, 4f, 20f, 20f, 1.5f)
        }
        path(fill = SolidColor(Color.Black)) {
            moveTo(8.6f, 8.6f); lineTo(15.4f, 8.6f); lineTo(15.4f, 15.4f); lineTo(8.6f, 15.4f); close()
        }
    }.build()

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

    /** lucide 的 svg 路径（ISC，已登记在「开源许可」里）照原样画。 */
    private fun lucide(name: String, vararg d: String): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
            for (p in d) {
                addPath(
                    pathData = addPathNodes(p),
                    stroke = SolidColor(Color.Black),
                    strokeLineWidth = 1.8f,
                    strokeLineCap = StrokeCap.Round,
                    strokeLineJoin = StrokeJoin.Round,
                )
            }
        }.build()

    /** 重新生成（miyu-web `said.js` 的 `rotate-cw`）。 */
    val Redo = lucide("rotate-cw", "M21 12a9 9 0 1 1-9-9c2.52 0 4.93 1 6.74 2.74L21 8", "M21 3v5h-5")

    /** 编辑（miyu-web `said.js` 的 `pencil`）。 */
    val Edit = lucide(
        "pencil",
        "M21.174 6.812a1 1 0 0 0-3.986-3.987L3.842 16.174a2 2 0 0 0-.5.83l-1.321 4.352a.5.5 0 0 0 .623.622l4.353-1.32a2 2 0 0 0 .83-.497z",
        "m15 5 4 4",
    )
}
