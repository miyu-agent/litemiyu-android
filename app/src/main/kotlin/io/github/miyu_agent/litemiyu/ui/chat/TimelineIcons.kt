package io.github.miyu_agent.litemiyu.ui.chat

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp
import io.github.miyu_agent.litemiyu.engine.StepIcon

/**
 * 时间线的图标：照 miyu-web `resources/timeline.json` 用 lucide 的图标（ISC 许可证，原文在「开源许可」里），路径从 miyu-web 的
 * `resources/lucide.json` 搬过来（圆、矩形、折线都换成了 path 的写法，h26 的 gen/lucide2kt.py；几段接成一串以后，后一段开头的小写 `m`
 * 是从上一段的终点算的，所以每一段用大写的 `M` 开头）。24×24、线宽 2、圆头，
 * 颜色由 Icon 的 tint 给。用到时才建。
 */
object TlIcons {
    private fun lucide(name: String, d: String): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).addPath(
            addPathNodes(d),
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 2f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        ).build()

    fun of(icon: StepIcon): ImageVector = when (icon) {
        StepIcon.THINK -> Atom
        StepIcon.COMMAND -> Terminal
        StepIcon.READ -> FileText
        StepIcon.WRITE, StepIcon.EDIT -> Pen
        StepIcon.HISTORY -> Search
        StepIcon.AGENT -> Bot
        StepIcon.MESSAGE -> BotMessage
        StepIcon.ASK -> Help
        StepIcon.JOBS -> ListChecks
        StepIcon.SESSIONS -> Sessions
        StepIcon.USAGE -> Gauge
        StepIcon.LOAD -> Download
        StepIcon.SCHEDULE -> Clock
        StepIcon.TOOL -> Wrench
        StepIcon.FAILED -> Alert
    }

    /** lucide `atom`。 */
    val Atom: ImageVector by lazy { lucide("atom", "M11 12a1 1 0 1 0 2 0a1 1 0 1 0 -2 0 M20.2 20.2c2.04-2.03.02-7.37-4.5-11.9-4.52-4.52-9.87-6.54-11.9-4.5-2.04 2.03-.02 7.37 4.5 11.9 4.52 4.52 9.87 6.54 11.9 4.5Z M15.7 15.7c4.52-4.52 6.54-9.87 4.5-11.9-2.03-2.04-7.37-.02-11.9 4.5-4.52 4.52-6.54 9.87-4.5 11.9 2.03 2.04 7.37.02 11.9-4.5Z") }

    /** lucide `square-terminal`。 */
    val Terminal: ImageVector by lazy { lucide("square-terminal", "m7 11 2-2-2-2 M11 13h4 M5 3h14a2 2 0 0 1 2 2v14a2 2 0 0 1 -2 2h-14a2 2 0 0 1 -2 -2v-14a2 2 0 0 1 2 -2z") }

    /** lucide `file-text`。 */
    val FileText: ImageVector by lazy { lucide("file-text", "M14.5 2H6a2 2 0 0 0-2 2v16a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V7.5L14.5 2z M14 2L14 8L20 8 M8 13L16 13 M8 17L16 17") }

    /** lucide `square-pen`。 */
    val Pen: ImageVector by lazy { lucide("square-pen", "M12 3H5a2 2 0 0 0-2 2v14a2 2 0 0 0 2 2h14a2 2 0 0 0 2-2v-7 M18.37 2.63a2.121 2.121 0 0 1 3 3L12 15l-4 1 1-4Z") }

    /** lucide `circle-alert`。 */
    val Alert: ImageVector by lazy { lucide("circle-alert", "M2 12a10 10 0 1 0 20 0a10 10 0 1 0 -20 0 M12 8L12 12 M12 16L12.01 16") }

    /** lucide `loader-circle`。 */
    val Loader: ImageVector by lazy { lucide("loader-circle", "M21 12a9 9 0 1 1-6.219-8.56") }

    /** lucide `chevron-right`。 */
    val Chevron: ImageVector by lazy { lucide("chevron-right", "m9 18 6-6-6-6") }

    /** lucide `search`。 */
    val Search: ImageVector by lazy { lucide("search", "M3 11a8 8 0 1 0 16 0a8 8 0 1 0 -16 0 M21 21l-4.3-4.3") }

    /** lucide `wrench`。 */
    val Wrench: ImageVector by lazy { lucide("wrench", "M14.7 6.3a1 1 0 0 0 0 1.4l1.6 1.6a1 1 0 0 0 1.4 0l3.77-3.77a6 6 0 0 1-7.94 7.94l-6.91 6.91a2.12 2.12 0 0 1-3-3l6.91-6.91a6 6 0 0 1 7.94-7.94z") }

    /** lucide `bot`。 */
    val Bot: ImageVector by lazy { lucide("bot", "M12 8V4H8 M6 8h12a2 2 0 0 1 2 2v8a2 2 0 0 1 -2 2h-12a2 2 0 0 1 -2 -2v-8a2 2 0 0 1 2 -2z M2 14h2 M20 14h2 M15 13v2 M9 13v2") }

    /** lucide `bot-message-square`。 */
    val BotMessage: ImageVector by lazy { lucide("bot-message-square", "M12 6V2H8 M8 18l-4 4V8a2 2 0 0 1 2-2h12a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2Z M2 12h2 M9 11v2 M15 11v2 M20 12h2") }

    /** lucide `list-checks`。 */
    val ListChecks: ImageVector by lazy { lucide("list-checks", "M3 17l2 2 4-4 M3 7l2 2 4-4 M13 6h8 M13 12h8 M13 18h8") }

    /** lucide `message-circle`。 */
    val Sessions: ImageVector by lazy { lucide("message-circle", "M21 15a4 4 0 0 1-4 4H8l-5 3V7a4 4 0 0 1 4-4h10a4 4 0 0 1 4 4z") }

    /** lucide `circle-help`。 */
    val Help: ImageVector by lazy { lucide("circle-help", "M2 12a10 10 0 1 0 20 0a10 10 0 1 0 -20 0 M9.09 9a3 3 0 0 1 5.83 1c0 2-3 3-3 3 M12 17h.01") }

    /** lucide `gauge`。 */
    val Gauge: ImageVector by lazy { lucide("gauge", "m12 14 4-4 M3.34 19a10 10 0 1 1 17.32 0") }

    /** lucide `download`。 */
    val Download: ImageVector by lazy { lucide("download", "M21 15v4a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-4 M7 10L12 15L17 10 M12 15L12 3") }

    /** lucide `clock`。 */
    val Clock: ImageVector by lazy { lucide("clock", "M2 12a10 10 0 1 0 20 0a10 10 0 1 0 -20 0 M12 6v6l4 2") }
}
