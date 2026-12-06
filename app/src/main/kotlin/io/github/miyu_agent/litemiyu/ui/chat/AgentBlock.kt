package io.github.miyu_agent.litemiyu.ui.chat

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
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
 * 子代理再派的（孙辈，核心 `jobs = 2` 起）照终端 TR-2 收放（[AgentRows.listed]）：在主会话时只画直接派的那一层，下面还有在跑的名字后面写「（+N）」；
 * 切进哪一个，从主会话到它这一路展开成树：孩子挂在父亲下面，名字前面 `├`、`└` 和父亲的圆同一列，父亲后面还有弟弟的往下画 `│`（[TreeLead]）；
 * 缩进最多三层（窄的、字大的更少，[AgentRows.indentCap]），更深的圆前面写层数。这一路上的各辈都画，可以超过两行（[AgentRows.shown]）。
 * 点一行切进去看它的对话（哪一层都行），点「主会话」回来（[onPick]，null 是主会话）。子代理最多画两行（项目主人 2026-12-06，[AgentRows.shown]），
 * 多的写一行「还有 N 个」（终端的字），点了开右侧边栏的「后台任务」卡（[onMore]，同输入框下面那一行里后台任务的入口）。
 *
 * 用时每秒走一次（只有在跑的时候；这一块自己的一个表，只改那一格的字），页面不在前台时不走。整块出来、收回去是这一叠里的一个
 * [Unfold]（[PulseDock]）；行数变化（又派了一个、做完了一个、前两个里做完一个以后下一个顶上来）每一行自己的 [Unfold]，同这一叠里别的行
 * （docs/02 第十一节第 20 条）：做完的那一行照最后的样子收、顶上来的那一行从 0 长出来，同一帧开始；「还有 N 个」那一行在的时候只换数、不动。
 * 高度变化都在跟随器管的「底下被占掉多少」里（第 18 条），正文不跳。
 */
@Composable
internal fun AgentBlock(rows: List<AgentRows.Row>, viewing: String?, onPick: (String?) -> Unit, onMore: () -> Unit) {
    val c = LocalLm.current
    val tc = tlColors()
    val shown = AgentRows.shown(rows)
    // 树最多缩进几层（终端 `indent_cap`：窗口每 12 列给一层）：终端的一列是一个汉字宽的一半，这里算状态行字号的一半（13sp 的一半，跟着字体放大）
    val column = with(LocalDensity.current) { (AgentStyle.fontSize / 2).toDp() }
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
    // 行数变化（又派了一个、做完了一个、下一个顶上来）：每一行自己出来、收回去（[Unfold]，同这一叠里别的行，docs/02 第十一节第 20 条）
    val lines = rememberDockRows<AgentRows.Row>()
    // 一行里的几段字放进同一个定死的格子（[onLine]）：子代理说的话里有要换字体的字时这一行不上下动（docs/02 第四节）
    val slot = rememberLineSlot(AgentStyle)
    BoxWithConstraints(Modifier.fillMaxWidth()) {
    val cap = AgentRows.indentCap((maxWidth / column).toInt())
    Column(Modifier.fillMaxWidth().testTag("agents")) {
        Line(dot = viewing == null, on = viewing == null, onClick = { MotionTrace.tap("agent main"); onPick(null) }, tag = "agent_main") {
            Text(stringResource(R.string.agents_main), color = if (viewing == null) c.text else tc.soft, style = AgentStyle, maxLines = 1, modifier = Modifier.onLine(slot))
        }
        for ((i, r) in lines.update(shown.rows) { it.job.job }.withIndex()) {
            key(r.key) { Unfold(r.visible, "dock-agent-${r.key}", grow = r.enter, onGone = { lines.gone(r.key) }) {
                val row = r.item
                val job = row.job
                val lead = AgentRows.lead(row, cap)
                Line(dot = row.viewing, on = row.viewing, onClick = { MotionTrace.tap("agent #$i ${job.job}"); onPick(job.job) }, tag = "agent_${job.job}", lead = lead) {
                    val color = if (row.viewing) c.text else tc.soft
                    // 名字（fork 出来的前面一个分叉记号，同终端）最多 [NAME_MAX]，放不下截短；缩进不从名字里扣，挤的是后面「正在做什么」那一格（终端也是名字
                    // 先放、「正在做什么」照剩下的截，帮手一百零一在字体 1.3 下看过：扣名字时第三层只剩三个字）
                    Text(
                        (if (job.fork) "⑂ " else "") + job.title,
                        color = color,
                        style = AgentStyle,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.onLine(slot).widthIn(max = NAME_MAX).testTag("agent_name_${job.job}"),
                    )
                    // 收着的（终端 TR-2）：名字后面「（+N）」，它直接派的、还在跑的有几个；名字截短时它不跟着被截掉
                    if (row.folded > 0) {
                        Text(
                            stringResource(R.string.agents_folded, row.folded),
                            color = color,
                            style = AgentStyle,
                            maxLines = 1,
                            modifier = Modifier.onLine(slot).testTag("agent_folded_${job.job}"),
                        )
                    }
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
        // 「还有 N 个」：数变了只换字，这一行不动；收的时候照最后的数画
        val moreN = lastShown(shown.more > 0, shown.more)
        Unfold(shown.more > 0, "dock-agents-more") { More(stringResource(R.string.agents_more, moreN)) { MotionTrace.tap("agents more"); onMore() } }
    }
    }
}

/**
 * 一行：前面的圆点（正在看的实心，终端 `●`、`○`），后面是 [content]。整行能点；看得见的行高 [ROW_HEIGHT]，触摸范围不往上下伸（相邻两行
 * 伸出去叠上的那一截只能归一行，等于每一行往上错一截，帮手九十二），离得近的那一行先接由 Compose 的最小触摸范围管。
 */
@Composable
private fun Line(dot: Boolean, on: Boolean, onClick: () -> Unit, tag: String, lead: AgentRows.Lead? = null, content: @Composable () -> Unit) {
    val c = LocalLm.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = ROW_HEIGHT)
            .clickable(role = Role.Button, onClick = onClick)
            .testTag(tag),
    ) {
        lead?.let { TreeLead(it) }
        // 圆点自己画（终端 `●`、`○`）：字的「○」在中文的字体里是全角的，字体 1.3 时比这一格还宽、贴到名字上（帮手九十七截图看到）
        val dotColor = if (on) c.text else c.faint
        Canvas(Modifier.width(18.dp).height(DOT)) {
            val r = DOT.toPx() / 2f
            val center = Offset(r, size.height / 2f)
            if (dot) drawCircle(dotColor, r, center) else drawCircle(dotColor, r - RING.toPx() / 2f, center, style = Stroke(RING.toPx()))
        }
        content()
    }
}

/** 「还有 N 个」：暗色（终端的提示行），和子代理的行同高、字对齐名字那一列；点了开右侧边栏的「后台任务」卡。 */
@Composable
private fun More(text: String, onClick: () -> Unit) {
    val c = LocalLm.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = ROW_HEIGHT)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(start = 18.dp)
            .testTag("agents_more"),
    ) {
        Text(text, color = c.faint, style = AgentStyle, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/**
 * 一行的高（「主会话」、每个子代理、「还有 N 个」同高）：原来 28dp，最多六行；2026-12-06 起最多四行（主会话、两个子代理、还有 N 个），
 * 提到 32dp，同编辑那一条（帮手九十七把 28、32、36dp 截图和排着的话一条放在一起比过）。不排到 44dp（一叠会太高）。
 */
private val ROW_HEIGHT = 32.dp
private val NAME_MAX = 140.dp

/** 圆点的直径、空心那一个的线宽（13sp 的「●」「○」在 1.0 的字体下差不多这么大）。 */
private val DOT = 9.dp
private val RING = 1.2.dp

/** 状态行的字：同排着的话（13sp）。 */
private val AgentStyle = TextStyle(fontSize = 13.sp, lineHeight = 20.sp)
