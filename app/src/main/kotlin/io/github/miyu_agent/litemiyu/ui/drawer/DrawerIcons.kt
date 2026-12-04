package io.github.miyu_agent.litemiyu.ui.drawer

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/**
 * 抽屉上的图标：照 miyu-web 左栏用的 lucide 图标（ISC 许可证，原文在「开源许可」里），路径从 miyu-web 的 `resources/lucide.json`
 * 搬过来（圆、矩形、线换成了 path 的写法；每一段开头的小写 `m` 换成大写 `M`：几段接成一串以后，小写的 `m` 是从上一段的
 * 终点算的）。多选的入口 `list-checks`，多选时的全选 `check-check`、删除 `trash-2`、退出 `x`，
 * 勾选框 `square`、`square-check`；「设置」那一行右边换明暗：深色时 `sun`、浅色时 `moon`（`sidebar.js` 的 `drawThemeButton`）。
 * 24×24、线宽 2、圆头，颜色由 Icon 的 tint 给。用到时才建。
 */
object DrawerIcons {
    private fun lucide(name: String, d: String): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).addPath(
            addPathNodes(d),
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 2f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        ).build()

    private const val SQUARE = "M5 3h14a2 2 0 0 1 2 2v14a2 2 0 0 1 -2 2h-14a2 2 0 0 1 -2 -2v-14a2 2 0 0 1 2 -2z"

    val ListChecks: ImageVector by lazy { lucide("list-checks", "M3 17l2 2 4-4 M3 7l2 2 4-4 M13 6h8 M13 12h8 M13 18h8") }
    val CheckCheck: ImageVector by lazy { lucide("check-check", "M18 6 7 17l-5-5 M22 10l-7.5 7.5L13 16") }
    val Trash: ImageVector by lazy {
        lucide("trash-2", "M3 6h18 M19 6v14c0 1-1 2-2 2H7c-1 0-2-1-2-2V6 M8 6V4c0-1 1-2 2-2h4c1 0 2 1 2 2v2 M10 11L10 17 M14 11L14 17")
    }
    val X: ImageVector by lazy { lucide("x", "M18 6 6 18 M6 6l12 12") }
    val Square: ImageVector by lazy { lucide("square", SQUARE) }
    val SquareCheck: ImageVector by lazy { lucide("square-check", "$SQUARE M9 12l2 2 4-4") }
    val Sun: ImageVector by lazy {
        lucide(
            "sun",
            "M8 12a4 4 0 1 0 8 0a4 4 0 1 0 -8 0 M12 2v2 M12 20v2 M4.93 4.93l1.42 1.42 M17.66 17.66l1.41 1.41 M2 12h2 M20 12h2 " +
                "M6.34 17.66l-1.41 1.41 M19.07 4.93l-1.41 1.41",
        )
    }
    val Moon: ImageVector by lazy { lucide("moon", "M12 3a6 6 0 0 0 9 9 9 9 0 1 1-9-9Z") }
}
