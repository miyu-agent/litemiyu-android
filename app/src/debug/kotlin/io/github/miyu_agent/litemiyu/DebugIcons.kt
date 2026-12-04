package io.github.miyu_agent.litemiyu

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.border
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp
import io.github.miyu_agent.litemiyu.engine.StepIcon
import io.github.miyu_agent.litemiyu.ui.chat.SmallStyle
import io.github.miyu_agent.litemiyu.ui.chat.TlIcons
import io.github.miyu_agent.litemiyu.ui.drawer.DrawerIcons
import io.github.miyu_agent.litemiyu.ui.side.SideIcons
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm

/** 图标放大了看（只在 debug 包里，帮手六十一核时间线图标用）：第一排是改以前的三条路径，下面是现在用的全部。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DebugIcons() {
    val c = LocalLm.current
    fun old(d: String) = ImageVector.Builder("old", 24.dp, 24.dp, 24f, 24f).addPath(
        addPathNodes(d), stroke = SolidColor(Color.Black), strokeLineWidth = 2f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round,
    ).build()
    val before = listOf(
        "search·old" to old("M3 11a8 8 0 1 0 16 0a8 8 0 1 0 -16 0 m21 21-4.3-4.3"),
        "bot-msg·old" to old("M12 6V2H8 m8 18-4 4V8a2 2 0 0 1 2-2h12a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2Z M2 12h2 M9 11v2 M15 11v2 M20 12h2"),
        "list-checks·old" to old("m3 17 2 2 4-4 m3 7 2 2 4-4 M13 6h8 M13 12h8 M13 18h8"),
    )
    val now = StepIcon.entries.map { it.name.lowercase() to TlIcons.of(it) } +
        listOf("loader" to TlIcons.Loader, "chevron" to TlIcons.Chevron, "panel-right" to SideIcons.PanelRight, "drawer-list" to DrawerIcons.ListChecks, "x" to DrawerIcons.X)
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(8.dp)) {
        for (group in listOf(before, now)) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(bottom = 12.dp)) {
                for ((name, icon) in group) {
                    Column {
                        Icon(icon, name, tint = c.text, modifier = Modifier.size(80.dp).border(1.dp, c.faint))
                        Text(name, color = c.dim, style = SmallStyle)
                    }
                }
            }
        }
    }
}
