package io.github.miyu_agent.litemiyu.ui.chat

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp
import io.github.miyu_agent.litemiyu.engine.StepIcon

/**
 * 时间线上每种工具一个图标，和状态的几个记号：24×24 的线条、1.8 粗、圆头（和 [io.github.miyu_agent.litemiyu.ui.LmIcons]
 * 一个风格），颜色由 Icon 的 tint 给。自己画，不加图标库。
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

    private fun PathBuilder.circle(cx: Float, cy: Float, r: Float) {
        moveTo(cx + r, cy)
        arcToRelative(r, r, 0f, true, true, -2 * r, 0f)
        arcToRelative(r, r, 0f, true, true, 2 * r, 0f)
        close()
    }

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

    /** 一页纸（右上折角）。 */
    private fun PathBuilder.page() {
        moveTo(14f, 3f); lineTo(7f, 3f)
        arcToRelative(2f, 2f, 0f, false, false, -2f, 2f)
        lineTo(5f, 19f)
        arcToRelative(2f, 2f, 0f, false, false, 2f, 2f)
        lineTo(17f, 21f)
        arcToRelative(2f, 2f, 0f, false, false, 2f, -2f)
        lineTo(19f, 8f); close()
        moveTo(14f, 3f); lineTo(14f, 8f); lineTo(19f, 8f)
    }

    /** 思考：一颗四角的星。 */
    val Think = icon("think") {
        moveTo(12f, 3f)
        quadTo(13f, 11f, 21f, 12f)
        quadTo(13f, 13f, 12f, 21f)
        quadTo(11f, 13f, 3f, 12f)
        quadTo(11f, 11f, 12f, 3f)
        close()
    }

    /** 执行命令：终端的方框、提示符和光标。 */
    val Command = icon("command") {
        roundRect(3f, 4.5f, 21f, 19.5f, 2.5f)
        moveTo(7f, 9.5f); lineTo(10f, 12f); lineTo(7f, 14.5f)
        moveTo(12.5f, 15f); lineTo(16.5f, 15f)
    }

    /** 读取：一页纸、两行字。 */
    val Read = icon("read") {
        page()
        moveTo(8.5f, 13f); lineTo(15.5f, 13f)
        moveTo(8.5f, 16.5f); lineTo(13f, 16.5f)
    }

    /** 写入：一页纸、一个加号。 */
    val Write = icon("write") {
        page()
        moveTo(12f, 11.5f); lineTo(12f, 17.5f)
        moveTo(9f, 14.5f); lineTo(15f, 14.5f)
    }

    /** 编辑：一支笔。 */
    val Edit = icon("edit") {
        moveTo(4f, 20f); lineTo(4.8f, 16f); lineTo(15.5f, 5.3f)
        arcToRelative(2.1f, 2.1f, 0f, false, true, 3f, 0f)
        lineTo(18.7f, 5.5f)
        arcToRelative(2.1f, 2.1f, 0f, false, true, 0f, 3f)
        lineTo(8f, 19.2f); close()
        moveTo(13.5f, 7.3f); lineTo(16.7f, 10.5f)
    }

    /** 翻历史：钟面加一道往回的箭头。 */
    val History = icon("history") {
        moveTo(4.5f, 12f)
        arcToRelative(7.5f, 7.5f, 0f, true, false, 2.2f, -5.3f)
        moveTo(4f, 4.5f); lineTo(4f, 8f); lineTo(7.5f, 8f)
        moveTo(12f, 8f); lineTo(12f, 12f); lineTo(15f, 14f)
    }

    /** 子代理：一个人。 */
    val Agent = icon("agent") {
        circle(12f, 8f, 3.5f)
        moveTo(5f, 20f)
        arcToRelative(7f, 6f, 0f, false, true, 14f, 0f)
    }

    /** 留言：一个对话气泡。 */
    val Message = icon("message") {
        moveTo(5f, 4.5f); lineTo(19f, 4.5f)
        arcToRelative(2f, 2f, 0f, false, true, 2f, 2f)
        lineTo(21f, 15f)
        arcToRelative(2f, 2f, 0f, false, true, -2f, 2f)
        lineTo(10f, 17f); lineTo(6f, 20.5f); lineTo(6f, 17f); lineTo(5f, 17f)
        arcToRelative(2f, 2f, 0f, false, true, -2f, -2f)
        lineTo(3f, 6.5f)
        arcToRelative(2f, 2f, 0f, false, true, 2f, -2f)
        close()
    }

    /** 提问：圆圈里一个问号。 */
    val Ask = icon("ask") {
        circle(12f, 12f, 9f)
        moveTo(9.5f, 9.5f)
        arcToRelative(2.6f, 2.6f, 0f, true, true, 3.6f, 2.4f)
        quadTo(12f, 12.5f, 12f, 13.8f)
        moveTo(12f, 17f); lineTo(12f, 17.1f)
    }

    /** 后台任务、会话、用量：一张单子。 */
    val Jobs = icon("jobs") {
        moveTo(9f, 6.5f); lineTo(20f, 6.5f)
        moveTo(9f, 12f); lineTo(20f, 12f)
        moveTo(9f, 17.5f); lineTo(20f, 17.5f)
        moveTo(4.5f, 6.5f); lineTo(4.6f, 6.5f)
        moveTo(4.5f, 12f); lineTo(4.6f, 12f)
        moveTo(4.5f, 17.5f); lineTo(4.6f, 17.5f)
    }

    /** 软件包：一个盒子。 */
    val Package = icon("package") {
        moveTo(12f, 3f); lineTo(20f, 7.5f); lineTo(20f, 16.5f); lineTo(12f, 21f); lineTo(4f, 16.5f); lineTo(4f, 7.5f); close()
        moveTo(4f, 7.5f); lineTo(12f, 12f); lineTo(20f, 7.5f)
        moveTo(12f, 12f); lineTo(12f, 21f)
    }

    /** 定时触发：沙漏。 */
    val Schedule = icon("schedule") {
        moveTo(6f, 3.5f); lineTo(18f, 3.5f)
        moveTo(6f, 20.5f); lineTo(18f, 20.5f)
        moveTo(7.5f, 3.5f); lineTo(7.5f, 7f); lineTo(12f, 12f); lineTo(16.5f, 7f); lineTo(16.5f, 3.5f)
        moveTo(7.5f, 20.5f); lineTo(7.5f, 17f); lineTo(12f, 12f); lineTo(16.5f, 17f); lineTo(16.5f, 20.5f)
    }

    /** 别的工具：一把扳手。 */
    val Tool = icon("tool") {
        moveTo(14.5f, 6.5f)
        arcToRelative(4.2f, 4.2f, 0f, false, false, 4.9f, 4.9f)
        lineTo(19.5f, 11.3f)
        moveTo(14.5f, 6.5f)
        arcToRelative(4.2f, 4.2f, 0f, false, true, 4.9f, -2.6f)
        lineTo(17f, 6.3f); lineTo(17.7f, 8.3f); lineTo(19.7f, 9f); lineTo(21f, 6.6f)
        moveTo(14.8f, 9.2f); lineTo(4.8f, 19.2f)
        arcToRelative(1.4f, 1.4f, 0f, false, false, 2f, 2f)
        lineTo(16.8f, 11.2f)
    }

    /** 收起那一行：一张打了勾的单子。 */
    val Steps = icon("steps") {
        moveTo(11f, 7f); lineTo(20f, 7f)
        moveTo(11f, 17f); lineTo(20f, 17f)
        moveTo(3.5f, 7f); lineTo(5.3f, 8.8f); lineTo(8f, 5.5f)
        moveTo(3.5f, 17f); lineTo(5.3f, 18.8f); lineTo(8f, 15.5f)
    }

    /** 一轮下面那一行开头的符号（终端上是「⊡」）：圆角的方框，中间一个点。 */
    val TurnEnd = icon("turn_end") {
        roundRect(4f, 4f, 20f, 20f, 3.5f)
        moveTo(12f, 12f); lineTo(12.01f, 12f)
    }

    /** 复制：两张叠着的纸。 */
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

    /** 状态：做完了。 */
    val Done = icon("done") { moveTo(5f, 12.5f); lineTo(10f, 17.5f); lineTo(19f, 7f) }

    /** 状态：失败。 */
    val Failed = icon("failed") {
        moveTo(6.5f, 6.5f); lineTo(17.5f, 17.5f)
        moveTo(17.5f, 6.5f); lineTo(6.5f, 17.5f)
    }

    /** 状态：被拦下、没执行（圆里一道斜杠）。 */
    val Blocked = icon("blocked") {
        circle(12f, 12f, 8.5f)
        moveTo(6f, 6f); lineTo(18f, 18f)
    }

    /** 收起、展开的小箭头（朝下；展开时转过来）。 */
    val ChevronDown = icon("chevron_down") { moveTo(6f, 9f); lineTo(12f, 15f); lineTo(18f, 9f) }

    fun of(icon: StepIcon): ImageVector = when (icon) {
        StepIcon.THINK -> Think
        StepIcon.COMMAND -> Command
        StepIcon.READ -> Read
        StepIcon.WRITE -> Write
        StepIcon.EDIT -> Edit
        StepIcon.HISTORY -> History
        StepIcon.AGENT -> Agent
        StepIcon.MESSAGE -> Message
        StepIcon.ASK -> Ask
        StepIcon.JOBS -> Jobs
        StepIcon.PACKAGE -> Package
        StepIcon.SCHEDULE -> Schedule
        StepIcon.TOOL -> Tool
    }
}
