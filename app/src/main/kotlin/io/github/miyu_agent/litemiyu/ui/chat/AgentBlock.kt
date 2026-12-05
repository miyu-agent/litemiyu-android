package io.github.miyu_agent.litemiyu.ui.chat

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import io.github.miyu_agent.litemiyu.ui.onLine
import io.github.miyu_agent.litemiyu.ui.rememberLineSlot
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.engine.AgentRows
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm
import kotlinx.coroutines.delay

/**
 * 子代理的状态行（docs/02 第二十一节，照终端 `lm2-ui` 的 `ui/agents.rs`、`docs/zh/guide/agents.md`「子代理」）：在输入框上面那一叠里，
 * 运行状态行下面、排着的话上面。`● 主会话` 一行，每个子代理一行 `○ 名字  正在做什么  token · 用时`；正在看的那一个实心圆、字照常的颜色，
 * 别的暗。名字对齐成一列（照列着的全部算宽，终端同样；手机上最多占四成），正在做什么是核心照终端写好的字（[io.github.miyu_agent.litemiyu.acp.Job.status]）。
 * 点一行切进去看它的对话，点「主会话」回来（[onPick]，null 是主会话）。多于五个的照终端收成「上面还有 N 个」「还有 N 个」，点了翻一页。
 *
 * 用时每秒走一次（只有在跑的时候；这一块自己的一个表，只改那一格的字），页面不在前台时不走。整块出来、收回去是这一叠里的一个
 * [Unfold]（[PulseDock]）；行数变化（又派了一个、做完了一个、翻一页）每一行自己的 [Unfold]，同这一叠里别的行（docs/02 第十一节第 20 条），
 * 高度变化都在跟随器管的「底下被占掉多少」里（第 18 条），正文不跳。
 */
@Composable
internal fun AgentBlock(rows: List<AgentRows.Row>, viewing: String?, onPick: (String?) -> Unit) {
    val c = LocalLm.current
    val tc = tlColors()
    var start by remember { mutableIntStateOf(0) }
    val aim = rows.indexOfFirst { it.viewing }.takeIf { it >= 0 }
    val w = AgentRows.reveal(rows.size, start, aim)
    if (w.start != start) start = w.start
    // 在跑的才走表：一秒一次，只在这一块里
    val anyRunning = rows.any { it.job.running }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(anyRunning, lifecycle) {
        if (!anyRunning) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                now = System.currentTimeMillis()
                delay(1000 - now % 1000)
            }
        }
    }
    // 行数变化（又派了一个、做完了一个、翻一页）：每一行自己出来、收回去（[Unfold]，同这一叠里别的行，docs/02 第十一节第 20 条）
    val lines = rememberDockRows<AgentRows.Row>()
    // 一行里的几段字放进同一个定死的格子（[onLine]）：子代理说的话里有要换字体的字时这一行不上下动（docs/02 第四节）
    val slot = rememberLineSlot(AgentStyle)
    Column(Modifier.fillMaxWidth().testTag("agents")) {
        Line(dot = viewing == null, on = viewing == null, onClick = { onPick(null) }, tag = "agent_main") {
            Text(stringResource(R.string.agents_main), color = if (viewing == null) c.text else tc.soft, style = AgentStyle, maxLines = 1, modifier = Modifier.onLine(slot))
        }
        val aboveN = lastShown(w.above, w.start)
        Unfold(w.above, "dock-agents-above") { Hint(stringResource(R.string.agents_more_above, aboveN)) { start = AgentRows.page(rows.size, start, down = false) } }
        for (r in lines.update(rows.subList(w.start, w.end)) { it.job.job }) {
            key(r.key) { Unfold(r.visible, "dock-agent-${r.key}", grow = r.enter, onGone = { lines.gone(r.key) }) {
                val row = r.item
                val job = row.job
                Line(dot = row.viewing, on = row.viewing, onClick = { onPick(job.job) }, tag = "agent_${job.job}") {
                    val color = if (row.viewing) c.text else tc.soft
                    // 名字（fork 出来的前面一个分叉记号，同终端）最多占这一行的四成，放不下截短
                    Text(
                        (if (job.fork) "⑂ " else "") + job.title,
                        color = color,
                        style = AgentStyle,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.onLine(slot).widthIn(max = NAME_MAX).testTag("agent_name_${job.job}"),
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        job.status.orEmpty(),
                        color = c.faint.takeIf { !row.viewing } ?: tc.soft,
                        style = AgentStyle,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f).onLine(slot).testTag("agent_status_${job.job}"),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        AgentRows.stats(job, now, Format::tokens, TlTime::job),
                        color = color,
                        style = AgentStyle,
                        maxLines = 1,
                        modifier = Modifier.onLine(slot).testTag("agent_stats_${job.job}"),
                    )
                }
            } }
        }
        val belowN = lastShown(w.below > 0, w.below)
        Unfold(w.below > 0, "dock-agents-below") { Hint(stringResource(R.string.agents_more, belowN)) { start = AgentRows.page(rows.size, start, down = true) } }
    }
}

/** 一行：前面的圆点（正在看的实心，终端 `●`、`○`），后面是 [content]。整行能点，触摸范围 48dp 由 Compose 补。 */
@Composable
private fun Line(dot: Boolean, on: Boolean, onClick: () -> Unit, tag: String, content: @Composable () -> Unit) {
    val c = LocalLm.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = ROW_HEIGHT)
            .clickable(role = Role.Button, onClick = onClick)
            .testTag(tag),
    ) {
        Text(if (dot) "●" else "○", color = if (on) c.text else c.faint, style = AgentStyle, modifier = Modifier.width(18.dp))
        content()
    }
}

/** 「上面还有 N 个」「还有 N 个」：暗色，点了往那边翻一页（终端点提示行）。 */
@Composable
private fun Hint(text: String, onClick: () -> Unit) {
    val c = LocalLm.current
    Text(
        text,
        color = c.faint,
        style = AgentStyle,
        maxLines = 1,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = ROW_HEIGHT)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(start = 18.dp, top = 4.dp, bottom = 4.dp)
            .testTag("agents_hint"),
    )
}

/** 一行的高（排着的话一条 44dp，这里没跟：见 docs/02 第四节，子代理那一块最多六行，排到 44dp 要占三分之一屏，等定）。 */
private val ROW_HEIGHT = 28.dp
private val NAME_MAX = 140.dp

/** 状态行的字：同排着的话（13sp）。 */
private val AgentStyle = TextStyle(fontSize = 13.sp, lineHeight = 20.sp)
