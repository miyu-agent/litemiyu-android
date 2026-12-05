package io.github.miyu_agent.litemiyu.ui.side

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.acp.Job
import io.github.miyu_agent.litemiyu.acp.JobKind
import io.github.miyu_agent.litemiyu.acp.JobOutput
import io.github.miyu_agent.litemiyu.engine.Engine
import io.github.miyu_agent.litemiyu.engine.JobsView
import io.github.miyu_agent.litemiyu.engine.jobOutput
import io.github.miyu_agent.litemiyu.engine.stopJob
import io.github.miyu_agent.litemiyu.ui.LmIcons
import io.github.miyu_agent.litemiyu.ui.chat.ThoughtBody
import io.github.miyu_agent.litemiyu.ui.chat.Tl
import io.github.miyu_agent.litemiyu.ui.chat.TlIcons
import io.github.miyu_agent.litemiyu.ui.chat.tlColors
import io.github.miyu_agent.litemiyu.ui.onLine
import io.github.miyu_agent.litemiyu.ui.rememberCopier
import io.github.miyu_agent.litemiyu.ui.rememberLineSlot
import io.github.miyu_agent.litemiyu.ui.settings.AskDialog
import io.github.miyu_agent.litemiyu.ui.settings.DialogTags
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm
import kotlinx.coroutines.delay

/**
 * 一条后台命令的输出（miyu-web 仪表盘点后台命令开的那一页：`view.js` 的 `showOutput`、`outputPane`；docs/02 第十八节）：整屏，盖在侧边栏
 * 上面，返回回到侧边栏。头一行返回箭头、终端图标、「命令 · 编号」（命令长的截命令，编号一直露着），右边复制（原来后台面板的，手机上
 * 没法框选一大段）、在跑的停止；下面先写完整的命令（等宽、`$ ` 打头，长的折行写全，超过 6 行在里面滚），再是输出（等宽、折行，贴着底：
 * 往上翻停住，翻回底接着贴；底下一行「跟着最新的」）。在跑的每秒再取一次（核心不推输出，docs/01 第十一节），结束了再取最后一次就停。
 *
 * 子代理（核心不能切进去看它的对话时，旧的核心）是它最近说的一段话，照 Markdown 画（同原来后台面板展开子代理那一行）。
 */
@Composable
fun JobOutputPage(engine: Engine, sessionId: String, jobId: String, onDismiss: () -> Unit) {
    val c = LocalLm.current
    val tc = tlColors()
    val list by engine.jobs.collectAsState()
    val job = list.jobs.firstOrNull { it.job == jobId }
    var output by remember(jobId) { mutableStateOf<JobOutput?>(null) }
    var asking by remember { mutableStateOf(false) }
    val running = job?.running == true
    LaunchedEffect(sessionId, jobId, running) {
        while (true) {
            engine.jobOutput(sessionId, jobId)?.let { if (output != it) output = it }
            if (!running) break
            delay(1000)
        }
    }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        // 整屏的对话框是另一个窗口：状态栏、导航栏的图标照页面的明暗（同文件的差异页）
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        val light = MaterialTheme.colorScheme.background.luminance() > 0.5f
        SideEffect {
            window?.let { w ->
                WindowCompat.getInsetsController(w, w.decorView).apply {
                    isAppearanceLightStatusBars = light
                    isAppearanceLightNavigationBars = light
                }
            }
        }
        Column(
            DialogTags
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .testTag("job_output_page"),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(Modifier.widthIn(max = 720.dp).fillMaxSize()) {
                val text = output?.let { JobsView.tail(it.text, it.truncated) }.orEmpty().trimEnd('\n')
                Head(job, jobId, text, onBack = onDismiss, onStop = { asking = true })
                if (job?.kind == JobKind.COMMAND && !job.command.isNullOrBlank()) {
                    FullCommand(job.command)
                    HorizontalDivider(thickness = 1.dp, color = tc.bodyLine)
                }
                val o = output
                when {
                    o == null -> Note(stringResource(R.string.jobs_loading))
                    // 没有输出、输出被清理了：核心写好的那一句（终端「没有输出」「输出已清理：……」）
                    text.isEmpty() -> Note(o.note ?: stringResource(R.string.side_no_output))
                    job?.kind == JobKind.AGENT -> Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).padding(16.dp)) {
                        Text(stringResource(R.string.jobs_said), color = c.faint, style = Tl.Soft.copy(fontSize = 12.sp), modifier = Modifier.padding(bottom = 6.dp))
                        SelectionContainer { ThoughtBody(text, tc.text) }
                    }
                    else -> Output(text, Modifier.weight(1f))
                }
            }
        }
    }
    if (asking && job != null) {
        AskDialog(
            title = stringResource(if (job.kind == JobKind.AGENT) R.string.jobs_stop_agent_title else R.string.jobs_stop_command_title),
            text = JobsView.short(JobsView.headline(job)) + "\n\n" + stringResource(R.string.jobs_stop_effect),
            confirm = stringResource(R.string.jobs_stop),
            danger = true,
            dismiss = stringResource(R.string.jobs_keep),
            onConfirm = {
                asking = false
                engine.stopJob(sessionId, job.job)
            },
            onDismiss = { asking = false },
        )
    }
}

/** 头一行：返回、终端图标、「命令 · 编号」（命令截，编号一直露着；miyu-web `outputLead`），右边复制、在跑的停止。 */
@Composable
private fun Head(job: Job?, jobId: String, text: String, onBack: () -> Unit, onStop: () -> Unit) {
    val c = LocalLm.current
    val tc = tlColors()
    val copy = rememberCopier()
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().height(56.dp)) {
        IconButton(onClick = onBack, modifier = Modifier.testTag("back")) {
            Icon(LmIcons.Back, stringResource(R.string.back), tint = c.text)
        }
        Icon(if (job?.kind == JobKind.AGENT) TlIcons.Bot else TlIcons.Terminal, null, tint = tc.soft, modifier = Modifier.size(16.dp))
        // 名字、编号两段放进同一个定死的格子、照基线对齐（docs/02 第四节）：名字里有表情、全角字时这一行不变高、字不上下挪
        val slot = rememberLineSlot(CardText)
        Row(Modifier.weight(1f).padding(start = 8.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            val name = job?.let { if (it.kind == JobKind.COMMAND) it.command?.lineSequence()?.firstOrNull()?.trim()?.ifEmpty { null } ?: it.title else JobsView.headline(it) } ?: jobId
            Text(
                name,
                color = c.text,
                style = if (job?.kind == JobKind.COMMAND) Tl.Mono.copy(fontSize = 13.sp) else CardText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false).alignByBaseline().onLine(slot).testTag("job_output_name"),
            )
            Text(
                buildAnnotatedString {
                    append(" · ")
                    withStyle(SpanStyle(fontFamily = Tl.Mono.fontFamily, fontSize = 11.sp)) { append(jobId) }
                },
                color = c.faint,
                style = CardText,
                maxLines = 1,
                modifier = Modifier.alignByBaseline().onLine(slot),
            )
        }
        if (text.isNotEmpty()) {
            IconButton(onClick = { copy(text) }, modifier = Modifier.testTag("job_output_copy")) {
                Icon(LmIcons.Copy, stringResource(R.string.copy), tint = c.dim, modifier = Modifier.size(18.dp))
            }
        }
        if (job?.running == true) {
            IconButton(onClick = onStop, modifier = Modifier.testTag("job_output_stop")) {
                Icon(LmIcons.Stop, stringResource(R.string.jobs_stop), tint = c.dim, modifier = Modifier.size(16.dp))
            }
        }
    }
}

/** 完整的命令（miyu-web `.dash-command-full`）：`$ ` 打头，等宽、折行写全，超过 6 行在里面滚，能选中复制；和输出同一块淡底。 */
@Composable
private fun FullCommand(command: String) {
    val tc = tlColors()
    val maxH = with(LocalDensity.current) { (Tl.Command.lineHeight * 6).toDp() } + 20.dp
    Box(
        Modifier
            .fillMaxWidth()
            .heightIn(max = maxH)
            .background(tc.bodyBg)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .testTag("job_output_command"),
    ) {
        SelectionContainer {
            Text(
                buildAnnotatedString {
                    withStyle(SpanStyle(color = tc.faint)) { append("$ ") }
                    append(command)
                },
                color = tc.text,
                style = Tl.Command,
            )
        }
    }
}

/**
 * 输出（miyu-web `.dash-output`、`.dash-follow`）：等宽、折行，贴着底；人往上翻停住，翻回底接着贴，贴着时底下一行「● 跟着最新的」。
 * 跟不跟只在人拖完的那一刻定（同原来后台面板的输出）。
 */
@Composable
private fun Output(text: String, modifier: Modifier) {
    val c = LocalLm.current
    val tc = tlColors()
    val v = rememberScrollState()
    var stick by remember { mutableStateOf(true) }
    var dragged by remember { mutableStateOf(false) }
    LaunchedEffect(v.isScrollInProgress) {
        if (v.isScrollInProgress) dragged = true
        else if (dragged) stick = v.value >= v.maxValue - 4
    }
    LaunchedEffect(text, v.maxValue) { if (stick && v.maxValue < Int.MAX_VALUE) v.scrollTo(v.maxValue) }
    Column(modifier.fillMaxWidth()) {
        Box(Modifier.fillMaxWidth().weight(1f).background(tc.bodyBg).verticalScroll(v).padding(horizontal = 16.dp, vertical = 12.dp).testTag("job_output")) {
            SelectionContainer { Text(text, color = tc.text, style = Tl.Command) }
        }
        if (stick) {
            HorizontalDivider(thickness = 1.dp, color = tc.bodyLine)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth().height(34.dp).padding(horizontal = 16.dp).testTag("job_output_follow"),
            ) {
                Box(Modifier.size(6.dp).background(c.accent, CircleShape))
                Text(stringResource(R.string.side_follow), color = c.faint, style = CardSmall)
            }
        }
    }
}

@Composable
private fun Note(text: String) {
    Text(text, color = tlColors().faint, style = Tl.Soft, modifier = Modifier.padding(16.dp))
}
