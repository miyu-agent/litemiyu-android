package io.github.miyu_agent.litemiyu.ui.sheets

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.acp.Job
import io.github.miyu_agent.litemiyu.acp.JobKind
import io.github.miyu_agent.litemiyu.acp.JobOutput
import io.github.miyu_agent.litemiyu.engine.Engine
import io.github.miyu_agent.litemiyu.engine.canViewAgent
import io.github.miyu_agent.litemiyu.engine.viewAgent
import io.github.miyu_agent.litemiyu.engine.JobsView
import io.github.miyu_agent.litemiyu.engine.jobOutput
import io.github.miyu_agent.litemiyu.engine.refreshJobs
import io.github.miyu_agent.litemiyu.engine.stopEverything
import io.github.miyu_agent.litemiyu.engine.stopJob
import io.github.miyu_agent.litemiyu.ui.chat.SmallStyle
import io.github.miyu_agent.litemiyu.ui.markdown.BodyStyle
import io.github.miyu_agent.litemiyu.ui.settings.AskDialog
import io.github.miyu_agent.litemiyu.ui.settings.DialogTags
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm
import kotlinx.coroutines.delay

/**
 * 后台面板（docs/02 第十六节）：底部面板，和「这个会话」一家。内容照 miyu-web `packages/jobs/panel.js`（标题「后台任务 · N 个运行中 ·
 * N 个已结束」、一行一个任务、展开看命令和输出、在跑的能停），分组和收起照终端（`jobs.rs`：后台命令、子代理各一组，结束的多于一个只露
 * 最近的一个）。[focus] 是打开时要定位、展开的那个任务（点时间线上那一步、叫醒那一行、被打断那一行进来的）。
 *
 * 只有面板开着才取东西：展开着的一行每秒取一次输出（终端 POLL 1 秒；结束了的只取一次），有子代理在跑时每秒取一次列表（子代理在做什么
 * 核心不发通知）；用时每秒走一次。面板关了这些都停。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun JobsSheet(engine: Engine, sessionId: String, turnRunning: Boolean, focus: String?, looping: Boolean = false, onDismiss: () -> Unit) {
    val c = LocalLm.current
    val list by engine.jobs.collectAsState()
    var open by remember { mutableStateOf(focus) }
    val showEnded = remember { mutableStateMapOf<JobKind, Boolean>() }
    var asking by remember { mutableStateOf<Job?>(null) }
    var askingAll by remember { mutableStateOf(false) }
    val outputs = remember { mutableStateMapOf<String, JobOutput>() }
    // 用时每秒走一次（只在有在跑的时候；面板关了就没了）
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val anyRunning = list.running > 0
    LaunchedEffect(anyRunning) {
        while (anyRunning) {
            now = System.currentTimeMillis()
            delay(1000 - now % 1000)
        }
        now = System.currentTimeMillis()
    }
    // 子代理在做什么：核心不发通知，面板开着、有子代理在跑时每秒取一次列表
    val agentsRunning = list.agents > 0
    LaunchedEffect(agentsRunning, sessionId) {
        while (agentsRunning) {
            delay(1000)
            engine.refreshJobs(sessionId)
        }
    }
    // 展开着的那一行的输出：展开时取一次，在跑的每秒再取（结束了再取最后一次就停）
    val openJob = list.jobs.firstOrNull { it.job == open }
    val openRunning = openJob?.running == true
    LaunchedEffect(open, openRunning, sessionId) {
        val id = open ?: return@LaunchedEffect
        while (true) {
            engine.jobOutput(sessionId, id)?.let { if (outputs[id] != it) outputs[id] = it }
            if (!openRunning) break
            delay(1000)
        }
    }
    val groups = remember(list, showEnded.toMap()) {
        JobKind.entries.map { k -> k to JobsView.rows(list.jobs, k, showEnded[k] == true) }.filter { it.second.isNotEmpty() }
    }
    val state = rememberLazyListState()
    // 定位：要的任务在收起的那一截里先把那一组展开，再滚到它那一行（头一行、每组的小标题各占一项）
    LaunchedEffect(focus) {
        val f = focus ?: return@LaunchedEffect
        val jobs = engine.jobs.value.jobs
        for (k in JobKind.entries) if (JobsView.hiddenWhenFolded(jobs, k, f)) showEnded[k] = true
        var index = 1
        for (k in JobKind.entries) {
            val rows = JobsView.rows(jobs, k, showEnded[k] == true)
            if (rows.isEmpty()) continue
            index++
            for (r in rows) {
                if (r is JobsView.Row.Item && r.job.job == f) {
                    withFrameNanos { }
                    state.scrollToItem(index)
                    return@LaunchedEffect
                }
                index++
            }
        }
    }
    ModalBottomSheet(onDismissRequest = onDismiss, modifier = DialogTags.testTag("jobs_sheet"), sheetState = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded))) {
        LazyColumn(state = state, modifier = Modifier.padding(start = 12.dp, end = 12.dp, bottom = 16.dp)) {
            item(key = "head") { Head(list.running, list.jobs.count { !it.running }) }
            if (groups.isEmpty()) {
                item(key = "empty") {
                    Text(stringResource(R.string.jobs_empty), color = c.dim, style = SmallStyle, modifier = Modifier.padding(start = 8.dp, top = 10.dp, bottom = 12.dp))
                }
            }
            for ((kind, rows) in groups) {
                item(key = "g-$kind") { GroupTitle(stringResource(if (kind == JobKind.AGENT) R.string.jobs_group_agents else R.string.jobs_group_commands)) }
                for (r in rows) when (r) {
                    is JobsView.Row.Item -> item(key = r.job.job) {
                        JobRow(
                            r.job,
                            now,
                            open = open == r.job.job,
                            // 子代理：点了切进去看它的对话（docs/02 第二十一节，核心带 agents 时）；后台命令照旧展开看输出
                            onToggle = {
                                if (engine.canViewAgent(r.job)) {
                                    onDismiss()
                                    engine.viewAgent(r.job.job)
                                } else {
                                    open = if (open == r.job.job) null else r.job.job
                                }
                            },
                            onStop = { asking = r.job },
                            output = outputs[r.job.job],
                        )
                    }
                    is JobsView.Row.Fold -> item(key = "fold-$kind") { FoldRow(r.hidden, r.open) { showEnded[kind] = !r.open } }
                }
            }
            if (JobsView.stopAllShown(turnRunning, list, looping)) {
                item(key = "stop_all") {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp)
                            .heightIn(min = 48.dp)
                            .clickable(role = Role.Button) { askingAll = true }
                            .testTag("jobs_stop_all"),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(stringResource(R.string.jobs_stop_all), color = c.error, style = BodyStyle, fontWeight = FontWeight.Medium)
                    }
                }
            }
        }
    }
    asking?.let { job ->
        AskDialog(
            title = stringResource(if (job.kind == JobKind.AGENT) R.string.jobs_stop_agent_title else R.string.jobs_stop_command_title),
            text = JobsView.short(JobsView.headline(job)) + "\n\n" + stringResource(R.string.jobs_stop_effect),
            confirm = stringResource(R.string.jobs_stop),
            dismiss = stringResource(R.string.jobs_keep),
            onConfirm = {
                asking = null
                engine.stopJob(sessionId, job.job)
            },
            onDismiss = { asking = null },
        )
    }
    if (askingAll) {
        AskDialog(
            title = stringResource(R.string.jobs_stop_all_title),
            text = stringResource(if (looping) R.string.jobs_stop_all_effect_loop else R.string.jobs_stop_all_effect),
            confirm = stringResource(R.string.jobs_stop_all),
            dismiss = stringResource(R.string.jobs_keep),
            onConfirm = {
                askingAll = false
                engine.stopEverything(sessionId)
            },
            onDismiss = { askingAll = false },
        )
    }
}

/** 头一行：「后台任务」（同别的面板的标题）· 几个运行中 · 几个已结束（miyu-web `.jobs-head`）。 */
@Composable
private fun Head(running: Int, finished: Int) {
    val c = LocalLm.current
    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(start = 8.dp, end = 8.dp)) {
        Text(stringResource(R.string.jobs_title), color = c.accent, fontWeight = FontWeight.Bold, style = BodyStyle)
        val counts = listOfNotNull(
            running.takeIf { it > 0 }?.let { stringResource(R.string.jobs_count_running, it) },
            finished.takeIf { it > 0 }?.let { stringResource(R.string.jobs_count_finished, it) },
        ).joinToString(" · ")
        if (counts.isNotEmpty()) Text(counts, color = c.faint, style = SmallStyle, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(bottom = 1.dp))
    }
}
