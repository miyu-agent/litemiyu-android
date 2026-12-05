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
 * （矩形、圆换成了 path 的写法，每一段用大写的 `M` 开头）。顶栏开右栏的按钮 `panel-right`（miyu-web 顶栏上开右边那一栏的按钮
 * `artifacts.js`）；侧边栏顶上收起的按钮 `x` 用抽屉那一份（`DrawerIcons.X`）；卡片里状态、种类的几个照仪表盘。24×24、线宽 2、圆头，颜色由 Icon 的 tint 给。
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

    // 仪表盘卡片里的（miyu-web `packages/dashboard/view.js`）：完成的勾、失败的叉、文件、分叉出来的子代理
    val Check: ImageVector by lazy { lucide("check", "M20 6 9 17l-5-5") }
    val CircleX: ImageVector by lazy { lucide("circle-x", "M2 12a10 10 0 1 0 20 0a10 10 0 1 0 -20 0 M15 9l-6 6 M9 9l6 6") }
    val File: ImageVector by lazy { lucide("file", "M15 2H6a2 2 0 0 0-2 2v16a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V7Z M14 2v4a2 2 0 0 0 2 2h4") }
    val FilePlus: ImageVector by lazy { lucide("file-plus", "M15 2H6a2 2 0 0 0-2 2v16a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V7Z M14 2v4a2 2 0 0 0 2 2h4 M9 15h6 M12 18v-6") }
    val GitFork: ImageVector by lazy {
        lucide("git-fork", "M9 18a3 3 0 1 0 6 0a3 3 0 1 0 -6 0 M3 6a3 3 0 1 0 6 0a3 3 0 1 0 -6 0 M15 6a3 3 0 1 0 6 0a3 3 0 1 0 -6 0 M18 9v2c0 .6-.4 1-1 1H7c-.6 0-1-.4-1-1V9 M12 12v3")
    }
    val ChevronUp: ImageVector by lazy { lucide("chevron-up", "m18 15-6-6-6 6") }

    /**
     * 顶栏右上角开右栏的按钮。lucide 原样的矩形是 18×18（3..21），画出来连线宽是 20×20，比左上角开会话抽屉的三条横线（16 宽、连圆头 18）
     * 宽、重一圈（项目主人：「右上角打开右侧边栏的图标太大」）。这里同比例缩成 16×16（4..20，竖线照原来 12/18 的位置），连线宽 18 宽，
     * 和三条横线一样宽；线宽照旧 2。miyu-web 左右两个开关（panel-left、panel-right）本来就是一样大的（16px）。
     */
    val PanelRight: ImageVector by lazy {
        lucide("panel-right", "M6 4h12a2 2 0 0 1 2 2v12a2 2 0 0 1 -2 2h-12a2 2 0 0 1 -2 -2v-12a2 2 0 0 1 2 -2z M14.67 4v16")
    }
}
