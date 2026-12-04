package io.github.miyu_agent.litemiyu.ui.sheets

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.acp.Job
import io.github.miyu_agent.litemiyu.acp.JobKind
import io.github.miyu_agent.litemiyu.acp.JobOutput
import io.github.miyu_agent.litemiyu.engine.JobsView
import io.github.miyu_agent.litemiyu.engine.StepLines
import io.github.miyu_agent.litemiyu.ui.LmIcons
import io.github.miyu_agent.litemiyu.ui.chat.SmallStyle
import io.github.miyu_agent.litemiyu.ui.chat.ThoughtBody
import io.github.miyu_agent.litemiyu.ui.chat.Tl
import io.github.miyu_agent.litemiyu.ui.chat.TlIcons
import io.github.miyu_agent.litemiyu.ui.chat.stepNameRes
import io.github.miyu_agent.litemiyu.ui.chat.tlColors
import io.github.miyu_agent.litemiyu.ui.rememberCopier
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm

/**
 * 后台面板里的一行（照 miyu-web `packages/jobs/panel.js` 的 `.jobs-row`，状态的字和颜色照终端 `ui/jobs_panel.rs`）：
 * 左边图标（后台命令 square-terminal、子代理 bot），名字（命令本身用等宽字；子代理是名字，下面一行暗色写它在调的工具），
 * 右边状态（在跑的「运行中 {用时}」每秒走；结束的是核心写好的那一句去掉括号），在跑的最右边一个停止键（miyu-web `.jobs-stop`）。
 * 点一行展开、收起看命令和输出（[JobBody]）。
 */
@Composable
internal fun JobRow(job: Job, now: Long, open: Boolean, onToggle: () -> Unit, onStop: () -> Unit, output: JobOutput?) {
    val c = LocalLm.current
    val tc = tlColors()
    val shape = RoundedCornerShape(9.dp)
    BoxWithConstraints(Modifier.fillMaxWidth().testTag("job_${job.job}")) {
    val rowWidth = maxWidth
    Column(Modifier.fillMaxWidth()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clip(shape)
                .background(if (open) tc.bodyBg else Color.Transparent)
                .clickable(onClickLabel = stringResource(R.string.jobs_show_output), onClick = onToggle)
                .padding(start = 8.dp, end = if (job.running) 0.dp else 8.dp),
        ) {
            Icon(
                if (job.kind == JobKind.AGENT) TlIcons.Bot else TlIcons.Terminal,
                null,
                tint = c.dim,
                modifier = Modifier.size(16.dp),
            )
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
                Text(
                    JobsView.headline(job),
                    color = if (job.running) c.text else c.dim,
                    style = if (job.kind == JobKind.COMMAND) Tl.Pre.copy(fontSize = SmallStyle.fontSize) else SmallStyle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                // 子代理在做什么：核心照终端状态行写好的那一格（「执行命令 · sleep 3」，核心 AD-51 起）；旧的核心只有工具名
                val doing = if (job.running && job.kind == JobKind.AGENT) job.status?.takeIf { it.isNotBlank() } ?: doingText(job.tools) else null
                if (doing != null) Text(doing, color = c.dim, style = Tl.Soft.copy(fontSize = Tl.Pre.fontSize), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.width(10.dp))
            val status = if (job.running) stringResource(R.string.jobs_running, JobsView.clock(JobsView.runningMs(job, now))) else JobsView.endedLabel(job)
            val color = when (JobsView.tone(job)) {
                JobsView.Tone.ERROR -> c.error
                JobsView.Tone.WARN -> c.warn
                JobsView.Tone.DIM -> c.dim
            }
            // 状态最多占这一行的四成五（「上次退出时已停止」这种长的最多折成三行、靠右），名字至少留下一半多（帮手五十三：原来长状态把命令挤得只剩「echo…」）
            Text(
                status,
                color = color,
                style = Tl.Pre,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.End,
                modifier = Modifier.widthIn(max = rowWidth * 0.45f).testTag("job_state_${job.job}"),
            )
            if (job.running) {
                IconButton(onClick = onStop, modifier = Modifier.size(44.dp).testTag("job_stop_${job.job}")) {
                    // miyu-web 的停止键：一个 9×9 的小方块
                    Icon(LmIcons.Stop, stringResource(R.string.jobs_stop), tint = c.dim, modifier = Modifier.size(12.dp))
                }
            }
        }
        if (open) JobBody(job, output, Modifier.padding(start = 34.dp, end = 4.dp, top = 4.dp, bottom = 8.dp))
    }
    }
}

/** 子代理这一步在调的几件工具（核心只给工具的名字，终端状态行写「工具显示名 · 对象」）；没在调工具的不写。 */
@Composable
private fun doingText(tools: List<String>): String? {
    if (tools.isEmpty()) return null
    val names = tools.map { t -> StepLines.nameOf(t)?.let { stringResource(stepNameRes(it)) } ?: t }
    return names.distinct().joinToString(" · ")
}

/**
 * 展开以后（miyu-web 预览：「命令」「输出」两段，小标签、等宽 12sp，输出最高约 220dp、里面滚、在底下时跟着新内容；终端面板写最后几行）。
 * 输出横着能滚、不折行，右上角「复制」。子代理是它最近说的一段话（还在干活的是这一轮到这一刻说的，报完了的是它交回的报告）。
 */
@Composable
private fun JobBody(job: Job, output: JobOutput?, modifier: Modifier) {
    val c = LocalLm.current
    val tc = tlColors()
    Column(
        modifier
            .fillMaxWidth()
            .background(tc.bodyBg, RoundedCornerShape(8.dp))
            .padding(horizontal = 10.dp, vertical = 9.dp)
            .testTag("job_body_${job.job}"),
    ) {
        if (job.kind == JobKind.COMMAND && job.command != null) {
            Label(stringResource(R.string.jobs_command))
            // 很长的命令最多露 8 行（同时间线里命令的 command_rows），在里面滚，不把输出挤出一屏
            val maxH = with(LocalDensity.current) { (Tl.Pre.lineHeight * StepLines.COMMAND_ROWS).toDp() }
            Box(Modifier.heightIn(max = maxH).verticalScroll(rememberScrollState())) {
                SelectionContainer { Text(job.command, color = tc.text, style = Tl.Pre) }
            }
            HorizontalDivider(Modifier.padding(vertical = 9.dp), thickness = 1.dp, color = tc.bodyLine)
        }
        val text = output?.let { JobsView.tail(it.text, it.truncated) }.orEmpty().trimEnd('\n')
        // 子代理还没说过话：不画「最近的回复」这一段（核心不给 note）
        if (job.kind == JobKind.AGENT && output != null && text.isEmpty()) return@Column
        Row(verticalAlignment = Alignment.CenterVertically) {
            Label(stringResource(if (job.kind == JobKind.AGENT) R.string.jobs_said else R.string.jobs_output), Modifier.weight(1f))
            if (text.isNotEmpty()) CopyButton(text)
        }
        when {
            output == null -> Text(stringResource(R.string.jobs_loading), color = tc.faint, style = Tl.Soft)
            // 没有输出、输出被清理了：核心写好的那一句（终端「没有输出」「输出已清理：……」）
            text.isEmpty() -> Text(output.note.orEmpty(), color = tc.faint, style = Tl.Soft)
            job.kind == JobKind.AGENT -> Box(Modifier.heightIn(max = 220.dp).verticalScroll(rememberScrollState())) {
                // 它说的话照 Markdown 画（同时间线里思考的全文：小一号；miyu-web 回报点开的报告也照 Markdown 画）
                SelectionContainer { ThoughtBody(text, tc.text) }
            }
            else -> OutputTail(text)
        }
    }
}

/** 输出的最后一截：等宽、不折行、横着能滚；最高约 220dp，里面竖着滚，在最底下时新来的输出跟着滚到底（miyu-web `preview.js`，人往上翻了不拽回去）。 */
@Composable
private fun OutputTail(text: String) {
    val tc = tlColors()
    val v = rememberScrollState()
    // 跟不跟只在人拖完的那一刻定（拖到最底下接着跟，停在上面就不跟）；一开始跟着
    var stick by remember { mutableStateOf(true) }
    var dragged by remember { mutableStateOf(false) }
    LaunchedEffect(v.isScrollInProgress) {
        if (v.isScrollInProgress) dragged = true
        else if (dragged) stick = v.value >= v.maxValue - 4
    }
    LaunchedEffect(text, v.maxValue) { if (stick && v.maxValue < Int.MAX_VALUE) v.scrollTo(v.maxValue) }
    Box(Modifier.heightIn(max = 220.dp).verticalScroll(v).horizontalScroll(rememberScrollState()).testTag("job_output")) {
        SelectionContainer { Text(text, color = tc.text, style = Tl.Pre, softWrap = false) }
    }
}

@Composable
private fun Label(text: String, modifier: Modifier = Modifier) {
    Text(text.uppercase(), color = tlColors().faint, style = Tl.Label, modifier = modifier.padding(bottom = 3.dp))
}

@Composable
private fun CopyButton(text: String) {
    val copy = rememberCopier()
    Box(
        Modifier
            .size(32.dp)
            .clickable(role = Role.Button, onClickLabel = stringResource(R.string.copy)) { copy(text) },
        contentAlignment = Alignment.Center,
    ) {
        Icon(LmIcons.Copy, stringResource(R.string.copy), tint = LocalLm.current.dim, modifier = Modifier.size(16.dp))
    }
}

/** 一组的小标题（「后台命令」「子代理」），同时间线细节的小标签。 */
@Composable
internal fun GroupTitle(text: String) {
    Text(
        text.uppercase(),
        color = tlColors().faint,
        style = Tl.Label,
        modifier = Modifier.fillMaxWidth().padding(start = 8.dp, top = 14.dp, bottom = 4.dp),
    )
}

/** 「已收起 N 个」「收起已结束的」（终端 jobs.more_ended、less_ended；miyu-web「已结束 N 个」那一行的样子：暗色小字、末尾一个箭头）。 */
@Composable
internal fun FoldRow(hidden: Int, open: Boolean, onClick: () -> Unit) {
    val c = LocalLm.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 44.dp)
            .clip(RoundedCornerShape(9.dp))
            .clickable(onClick = onClick)
            .padding(start = 34.dp, end = 8.dp)
            .testTag("jobs_fold"),
    ) {
        Text(
            if (open) stringResource(R.string.jobs_less_ended) else stringResource(R.string.jobs_more_ended, hidden),
            color = c.dim,
            style = SmallStyle,
        )
    }
}
