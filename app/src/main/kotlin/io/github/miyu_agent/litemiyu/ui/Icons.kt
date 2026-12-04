package io.github.miyu_agent.litemiyu.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/** 自己画的几个图标（24×24 的线条，颜色由 Icon 的 tint 给），不加图标库。 */
object LmIcons {
    private fun icon(name: String, fill: Boolean = false, draw: PathBuilder.() -> Unit): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
            path(
                fill = if (fill) SolidColor(Color.Black) else null,
                stroke = if (fill) null else SolidColor(Color.Black),
                strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
                pathBuilder = draw,
            )
        }.build()

    val Menu = icon("menu") {
        moveTo(4f, 7f); lineTo(20f, 7f)
        moveTo(4f, 12f); lineTo(20f, 12f)
        moveTo(4f, 17f); lineTo(20f, 17f)
    }

    val Send = icon("send") {
        moveTo(12f, 19f); lineTo(12f, 5f)
        moveTo(6f, 11f); lineTo(12f, 5f); lineTo(18f, 11f)
    }

    val Stop = icon("stop", fill = true) {
        moveTo(7f, 7f); lineTo(17f, 7f); lineTo(17f, 17f); lineTo(7f, 17f); close()
    }

    val Copy = icon("copy") {
        moveTo(9f, 9f); lineTo(19f, 9f); lineTo(19f, 19f); lineTo(9f, 19f); close()
        moveTo(5f, 15f); lineTo(5f, 5f); lineTo(15f, 5f)
    }

    val Down = icon("down") {
        moveTo(12f, 5f); lineTo(12f, 19f)
        moveTo(6f, 13f); lineTo(12f, 19f); lineTo(18f, 13f)
    }

    val Plus = icon("plus") {
        moveTo(12f, 5f); lineTo(12f, 19f)
        moveTo(5f, 12f); lineTo(19f, 12f)
    }

    /** 输入框左边那个次要的「＋」：线细一点（1.5，20dp 时约 1.25dp），比发送键明显轻。 */
    val PlusThin = ImageVector.Builder("plus_thin", 24.dp, 24.dp, 24f, 24f).apply {
        path(stroke = SolidColor(Color.Black), strokeLineWidth = 1.5f, strokeLineCap = StrokeCap.Round) {
            moveTo(12f, 5f); lineTo(12f, 19f)
            moveTo(5f, 12f); lineTo(19f, 12f)
        }
    }.build()

    val Check = icon("check") {
        moveTo(5f, 12.5f); lineTo(10f, 17.5f); lineTo(19f, 7f)
    }

    val Back = icon("back") {
        moveTo(19f, 12f); lineTo(5f, 12f)
        moveTo(11f, 6f); lineTo(5f, 12f); lineTo(11f, 18f)
    }

    /** 去别的会话（lucide `arrow-up-right`，miyu-web 别的会话发来的那一行后面）。 */
    val ArrowUpRight = icon("arrow_up_right") {
        moveTo(7f, 7f); lineTo(17f, 7f); lineTo(17f, 17f)
        moveTo(7f, 17f); lineTo(17f, 7f)
    }

    val Chevron = icon("chevron") {
        moveTo(9f, 6f); lineTo(15f, 12f); lineTo(9f, 18f)
    }

    /** 朝下的小箭头：输入框第二行模型那一格的末尾（点了弹出换模型的面板）。 */
    val ChevronDown = icon("chevron_down") {
        moveTo(6f, 9f); lineTo(12f, 15f); lineTo(18f, 9f)
    }

    /** 设置：一个齿轮（圆加八个齿）。 */
    val Gear = icon("gear") {
        moveTo(15f, 12f)
        arcToRelative(3f, 3f, 0f, true, true, -6f, 0f)
        arcToRelative(3f, 3f, 0f, true, true, 6f, 0f)
        close()
        for (k in 0 until 8) {
            val a = Math.toRadians(k * 45.0)
            val cx = 12f + 6.2f * kotlin.math.cos(a).toFloat()
            val cy = 12f + 6.2f * kotlin.math.sin(a).toFloat()
            val ex = 12f + 8.8f * kotlin.math.cos(a).toFloat()
            val ey = 12f + 8.8f * kotlin.math.sin(a).toFloat()
            moveTo(cx, cy); lineTo(ex, ey)
        }
        moveTo(18.2f, 12f)
        arcToRelative(6.2f, 6.2f, 0f, true, true, -12.4f, 0f)
        arcToRelative(6.2f, 6.2f, 0f, true, true, 12.4f, 0f)
        close()
    }

    /** 显示密码：一只眼睛。 */
    val Eye = icon("eye") {
        moveTo(2f, 12f)
        quadTo(12f, 3f, 22f, 12f)
        quadTo(12f, 21f, 2f, 12f)
        close()
        moveTo(15f, 12f)
        arcToRelative(3f, 3f, 0f, true, true, -6f, 0f)
        arcToRelative(3f, 3f, 0f, true, true, 6f, 0f)
        close()
    }

    /** 藏起密码：眼睛上一道斜线。 */
    val EyeOff = icon("eye_off") {
        moveTo(2f, 12f)
        quadTo(12f, 3f, 22f, 12f)
        quadTo(12f, 21f, 2f, 12f)
        close()
        moveTo(4f, 4f); lineTo(20f, 20f)
    }

    /** 搜索：放大镜。 */
    val Search = icon("search") {
        moveTo(17f, 10.5f)
        arcToRelative(6.5f, 6.5f, 0f, true, true, -13f, 0f)
        arcToRelative(6.5f, 6.5f, 0f, true, true, 13f, 0f)
        close()
        moveTo(15.5f, 15.5f); lineTo(20f, 20f)
    }

    val Close = icon("close") {
        moveTo(6f, 6f); lineTo(18f, 18f)
        moveTo(18f, 6f); lineTo(6f, 18f)
    }

    /** 撤回：向左回转的箭头。 */
    val Undo = icon("undo") {
        moveTo(9f, 14f); lineTo(4f, 9f); lineTo(9f, 4f)
        moveTo(4f, 9f); lineTo(14.5f, 9f)
        arcToRelative(5.5f, 5.5f, 0f, false, true, 0f, 11f)
        lineTo(11f, 20f)
    }

    /** 排队：一个时钟。 */
    val Clock = icon("clock") {
        moveTo(21f, 12f)
        arcToRelative(9f, 9f, 0f, true, true, -18f, 0f)
        arcToRelative(9f, 9f, 0f, true, true, 18f, 0f)
        close()
        moveTo(12f, 7f); lineTo(12f, 12f); lineTo(15.5f, 14f)
    }

    /** 附件：回形针。 */
    val Attach = icon("attach") {
        moveTo(16f, 7f); lineTo(16f, 16f)
        arcToRelative(4f, 4f, 0f, false, true, -8f, 0f)
        lineTo(8f, 6f)
        arcToRelative(2.5f, 2.5f, 0f, false, true, 5f, 0f)
        lineTo(13f, 15f)
        arcToRelative(1f, 1f, 0f, false, true, -2f, 0f)
        lineTo(11f, 8f)
    }
}
