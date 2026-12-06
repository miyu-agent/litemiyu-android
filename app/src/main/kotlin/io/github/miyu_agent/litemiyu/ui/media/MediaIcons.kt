package io.github.miyu_agent.litemiyu.ui.media

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/** 附件和图片用的几个图标（24×24 的线条，同 LmIcons 的画法；颜色由 Icon 的 tint 给）。 */
object MediaIcons {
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

    /** 图片：一个框、一座山、一个太阳。 */
    val Image = icon("image") {
        moveTo(5f, 4f); lineTo(19f, 4f)
        arcToRelative(1f, 1f, 0f, false, true, 1f, 1f); lineTo(20f, 19f)
        arcToRelative(1f, 1f, 0f, false, true, -1f, 1f); lineTo(5f, 20f)
        arcToRelative(1f, 1f, 0f, false, true, -1f, -1f); lineTo(4f, 5f)
        arcToRelative(1f, 1f, 0f, false, true, 1f, -1f); close()
        moveTo(4f, 16f); lineTo(9f, 11f); lineTo(14f, 16f)
        moveTo(13f, 15f); lineTo(15.5f, 12.5f); lineTo(20f, 17f)
        moveTo(16.5f, 8.5f)
        arcToRelative(1.5f, 1.5f, 0f, true, true, -3f, 0f)
        arcToRelative(1.5f, 1.5f, 0f, true, true, 3f, 0f)
    }

    /** 文件加号：折了一个角的纸，中间一个加号（拖着文件悬在对话页上时，同 miyu-web 的 `file-plus`）。 */
    val FilePlus = icon("file_plus") {
        moveTo(14f, 3f); lineTo(7f, 3f)
        arcToRelative(1f, 1f, 0f, false, false, -1f, 1f); lineTo(6f, 20f)
        arcToRelative(1f, 1f, 0f, false, false, 1f, 1f); lineTo(17f, 21f)
        arcToRelative(1f, 1f, 0f, false, false, 1f, -1f); lineTo(18f, 7f); close()
        moveTo(14f, 3f); lineTo(14f, 7f); lineTo(18f, 7f)
        moveTo(12f, 11f); lineTo(12f, 17f)
        moveTo(9f, 14f); lineTo(15f, 14f)
    }

    /** 相机。 */
    val Camera = icon("camera") {
        moveTo(4f, 8f); lineTo(4f, 18f)
        arcToRelative(1f, 1f, 0f, false, false, 1f, 1f); lineTo(19f, 19f)
        arcToRelative(1f, 1f, 0f, false, false, 1f, -1f); lineTo(20f, 8f)
        arcToRelative(1f, 1f, 0f, false, false, -1f, -1f); lineTo(16f, 7f)
        lineTo(14.5f, 5f); lineTo(9.5f, 5f); lineTo(8f, 7f); lineTo(5f, 7f)
        arcToRelative(1f, 1f, 0f, false, false, -1f, 1f); close()
        moveTo(15.5f, 13f)
        arcToRelative(3.5f, 3.5f, 0f, true, true, -7f, 0f)
        arcToRelative(3.5f, 3.5f, 0f, true, true, 7f, 0f)
    }

    /** 文件：折了一个角的纸。 */
    val File = icon("file") {
        moveTo(14f, 3f); lineTo(7f, 3f)
        arcToRelative(1f, 1f, 0f, false, false, -1f, 1f); lineTo(6f, 20f)
        arcToRelative(1f, 1f, 0f, false, false, 1f, 1f); lineTo(17f, 21f)
        arcToRelative(1f, 1f, 0f, false, false, 1f, -1f); lineTo(18f, 7f); close()
        moveTo(14f, 3f); lineTo(14f, 7f); lineTo(18f, 7f)
        moveTo(9f, 12f); lineTo(15f, 12f)
        moveTo(9f, 16f); lineTo(15f, 16f)
    }

    /** 用别的应用打开：一个框，右上角一个往外的箭头。 */
    val OpenExternal = icon("open_external") {
        moveTo(18f, 13f); lineTo(18f, 19f)
        arcToRelative(1f, 1f, 0f, false, true, -1f, 1f); lineTo(5f, 20f)
        arcToRelative(1f, 1f, 0f, false, true, -1f, -1f); lineTo(4f, 7f)
        arcToRelative(1f, 1f, 0f, false, true, 1f, -1f); lineTo(11f, 6f)
        moveTo(15f, 4f); lineTo(20f, 4f); lineTo(20f, 9f)
        moveTo(10f, 14f); lineTo(20f, 4f)
    }

    /** 文件夹（更换工作目录）。 */
    val Folder = icon("folder") {
        moveTo(3f, 7f); lineTo(3f, 18f)
        arcToRelative(1f, 1f, 0f, false, false, 1f, 1f); lineTo(20f, 19f)
        arcToRelative(1f, 1f, 0f, false, false, 1f, -1f); lineTo(21f, 9f)
        arcToRelative(1f, 1f, 0f, false, false, -1f, -1f); lineTo(12f, 8f)
        lineTo(10f, 5f); lineTo(4f, 5f)
        arcToRelative(1f, 1f, 0f, false, false, -1f, 1f); close()
    }

    /** 开着的锁（允许访问所有文件）。 */
    val Unlock = icon("unlock") {
        moveTo(6f, 11f); lineTo(18f, 11f)
        arcToRelative(1f, 1f, 0f, false, true, 1f, 1f); lineTo(19f, 20f)
        arcToRelative(1f, 1f, 0f, false, true, -1f, 1f); lineTo(6f, 21f)
        arcToRelative(1f, 1f, 0f, false, true, -1f, -1f); lineTo(5f, 12f)
        arcToRelative(1f, 1f, 0f, false, true, 1f, -1f); close()
        moveTo(8f, 11f); lineTo(8f, 7f)
        arcToRelative(4f, 4f, 0f, false, true, 7.9f, -0.9f)
        moveTo(12f, 15f); lineTo(12f, 17f)
    }

    /** 分享：三个点连两条线。 */
    val Share = icon("share") {
        for ((x, y) in listOf(18f to 5f, 6f to 12f, 18f to 19f)) {
            moveTo(x + 2.5f, y)
            arcToRelative(2.5f, 2.5f, 0f, true, true, -5f, 0f)
            arcToRelative(2.5f, 2.5f, 0f, true, true, 5f, 0f)
        }
        moveTo(8.2f, 10.8f); lineTo(15.8f, 6.2f)
        moveTo(8.2f, 13.2f); lineTo(15.8f, 17.8f)
    }

    /** 跳转消息：三行字，第一行前面一个往上的箭头。 */
    val Jump = icon("jump") {
        moveTo(6f, 9f); lineTo(6f, 4f)
        moveTo(3.5f, 6.5f); lineTo(6f, 4f); lineTo(8.5f, 6.5f)
        moveTo(11f, 6f); lineTo(20f, 6f)
        moveTo(4f, 13f); lineTo(20f, 13f)
        moveTo(4f, 19f); lineTo(16f, 19f)
    }

    /** 文件修改：一支笔。 */
    val Edits = icon("edits") {
        moveTo(4f, 20f); lineTo(4.8f, 16.2f); lineTo(15.5f, 5.5f)
        arcToRelative(2f, 2f, 0f, false, true, 2.8f, 0f); lineTo(18.5f, 5.7f)
        arcToRelative(2f, 2f, 0f, false, true, 0f, 2.8f); lineTo(7.8f, 19.2f); close()
        moveTo(13.5f, 7.5f); lineTo(16.5f, 10.5f)
    }
}
