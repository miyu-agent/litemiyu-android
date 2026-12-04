package io.github.miyu_agent.litemiyu.ui.side

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/**
 * 右侧边栏的图标：照 miyu-web 用的 lucide 图标（ISC 许可证，原文在「开源许可」里），路径从 miyu-web 的 `resources/lucide.json` 搬过来
 * （矩形换成了 path 的写法，每一段用大写的 `M` 开头）。顶栏开右栏的按钮 `panel-right`（miyu-web 顶栏上开右边那一栏的按钮
 * `artifacts.js`）；侧边栏顶上收起的按钮 `x` 用抽屉那一份（`DrawerIcons.X`）。24×24、线宽 2、圆头，颜色由 Icon 的 tint 给。
 */
object SideIcons {
    private fun lucide(name: String, d: String): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).addPath(
            addPathNodes(d),
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 2f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        ).build()

    val PanelRight: ImageVector by lazy {
        lucide("panel-right", "M5 3h14a2 2 0 0 1 2 2v14a2 2 0 0 1 -2 2h-14a2 2 0 0 1 -2 -2v-14a2 2 0 0 1 2 -2z M15 3v18")
    }
}
