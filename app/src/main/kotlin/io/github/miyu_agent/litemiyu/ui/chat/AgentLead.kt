package io.github.miyu_agent.litemiyu.ui.chat

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.miyu_agent.litemiyu.engine.AgentRows
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm

/**
 * 子代理状态行里名字前面的连线（终端 TR-1 `ui/agents.rs` 的 `branch_lead`，docs/02 第二十一节）：每一格同圆点那一格宽（[UNIT]，终端「● 」的两列），
 * 竖线落在那一格的圆心那一列（圆点画在格子左边，圆心离左边 4.5dp），所以孩子的 `├`、`└` 和父亲的圆在同一列。前面几格是各祖先那一列（后面还有弟弟的
 * 画一道竖线 `│`，没有的空着）；最后一格是 `├`（竖线贯穿这一行，中间往右一道横线）或者 `└`（竖线到中间拐过去）。横线停在离孩子的圆一个空格远的地方
 * （终端 `├ ○` 中间的空格）。线是直角的（终端的制表符），不用 miyu-web 侧边栏的圆角。深过缩进上限的，圆前面写层数 `5›`（终端同样）。
 */
@Composable
internal fun TreeLead(lead: AgentRows.Lead) {
    val c = LocalLm.current
    if (lead.units > 0) {
        val color = c.faint
        Canvas(Modifier.width(UNIT * lead.units).height(LEAD_HEIGHT).testTag("agent_lead")) {
            val w = 1.dp.toPx()
            val unit = UNIT.toPx()
            val dot = DOT_CENTER.toPx()
            val h = size.height
            val mid = h / 2f
            lead.guides.forEachIndexed { i, on ->
                if (on) drawLine(color, Offset(unit * i + dot, 0f), Offset(unit * i + dot, h), w)
            }
            if (lead.elbow) {
                val x = unit * lead.guides.size + dot
                drawLine(color, Offset(x, 0f), Offset(x, if (lead.last) mid else h), w)
                drawLine(color, Offset(x, mid), Offset(x + unit - dot - GAP.toPx(), mid), w)
            }
        }
    }
    lead.level?.let {
        Text("$it›", color = c.faint, style = LevelStyle, maxLines = 1, modifier = Modifier.testTag("agent_level"))
        Spacer(Modifier.width(4.dp))
    }
}

/** 一格缩进：同圆点那一格（`AgentBlock` 的 `Line` 里圆点画在 18dp 宽的格子里）。 */
internal val UNIT = 18.dp

/** 圆心离格子左边多远（圆点直径 9dp，画在格子左边）。 */
private val DOT_CENTER = 4.5.dp

/** 横线停在离下一格（孩子的圆）多远。 */
private val GAP = 5.dp

/** 连线占的高：同一行的高（`AgentBlock` 的 `ROW_HEIGHT`），上下两行的竖线接上。 */
private val LEAD_HEIGHT = 32.dp

/** 层数记号的字：同状态行（13sp）。 */
private val LevelStyle = TextStyle(fontSize = 13.sp, lineHeight = 20.sp)
