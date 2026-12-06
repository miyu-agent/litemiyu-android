package io.github.miyu_agent.litemiyu.ui.side

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DrawerDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.acp.Job
import io.github.miyu_agent.litemiyu.acp.JobKind
import io.github.miyu_agent.litemiyu.acp.LoopState
import io.github.miyu_agent.litemiyu.engine.ChatItem
import io.github.miyu_agent.litemiyu.engine.Engine
import io.github.miyu_agent.litemiyu.engine.JobsView
import io.github.miyu_agent.litemiyu.engine.OpenSession
import io.github.miyu_agent.litemiyu.engine.canViewAgent
import io.github.miyu_agent.litemiyu.engine.mainSession
import io.github.miyu_agent.litemiyu.engine.stopEverything
import io.github.miyu_agent.litemiyu.engine.stopJob
import io.github.miyu_agent.litemiyu.engine.viewAgent
import io.github.miyu_agent.litemiyu.ui.chat.Tl
import io.github.miyu_agent.litemiyu.ui.chat.reducedMotion
import io.github.miyu_agent.litemiyu.ui.drawer.DrawerIcons
import io.github.miyu_agent.litemiyu.ui.onLine
import io.github.miyu_agent.litemiyu.ui.rememberLineSlot
import io.github.miyu_agent.litemiyu.ui.settings.AskDialog
import io.github.miyu_agent.litemiyu.ui.sheets.FileDiffPage
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * 右侧边栏（docs/02 第十八节）：内容照 miyu-web 的右侧边栏（软件包「仪表盘」`packages/dashboard/` 那一叠卡片），LiteMiyu 有的两张——
 * 「后台任务」（这个会话的子代理和后台命令，循环、定时触发也是这张卡里的一行）和「文件修改」；待办、展示文件核心没有，不做。
 * 开合照 miyu-web `side.js` 窗口不够宽时的 `overlay`：从右边滑出来，盖在对话页上面、不推正文；点外面、返回键、顶上的收起按钮、往右拖着收起。
 * 和左边的会话抽屉对称：同一个面板（`ModalDrawerSheet` 换成从右边出，圆角在左边）、同样的宽、遮罩、开合的过渡和门槛（[SideState]）。
 * 收着时一个节点都不组合。
 *
 * 画的是主会话的（看着子代理的对话时也是，正在看的那一行高亮，miyu-web「点子代理在主区打开它，这一栏留着、照旧画主会话的」）。
 * [onOutput] 开一条后台命令的输出页（盖在侧边栏上面，返回回到侧边栏），[onLoop] 开循环的详情。
 */
@Composable
fun SidePanel(side: SideState, engine: Engine, onOutput: (sessionId: String, job: String) -> Unit, onLoop: (LoopState) -> Unit) {
    if (!side.shown) return
    BackHandler(side.target) { side.close() }
    Overlay(side) { SideBody(side, engine, onOutput, onLoop) }
}

/** 遮罩和从右边出来的面板；整块认横着拖（往右收、往左开），点遮罩收起（同 M3 抽屉）。 */
@Composable
private fun Overlay(side: SideState, content: @Composable () -> Unit) {
    val scrim = DrawerDefaults.scrimColor
    BoxWithConstraints(Modifier.fillMaxSize().testTag("side_panel")) {
        val widthPx = with(LocalDensity.current) { minOf(maxWidth, SideMaxWidth).toPx() }
        SideEffect { side.widthPx = widthPx }
        val drag = rememberDraggableState { d -> side.dragBy(-d) }
        Box(Modifier.fillMaxSize().draggable(drag, Orientation.Horizontal, onDragStopped = { v -> side.release(-v) })) {
            Canvas(Modifier.fillMaxSize().pointerInput(side) { detectTapGestures { side.close() } }) {
                drawRect(scrim, alpha = side.fraction)
            }
            // 从右边出：面板贴着右边放（横屏、平板上屏幕比面板宽；12-04 那一版放在左边了），在 RTL 里排（圆角在左边、让开右边的系统栏），
            // 里面的字照常从左往右
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopEnd) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    ModalDrawerSheet(Modifier.graphicsLayer { translationX = (1f - side.fraction) * widthPx }) {
                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) { content() }
                    }
                }
            }
        }
    }
}

/**
 * 侧边栏要的、主会话的几样（[SideFacts] 那一份是状态面板用的）：看着子代理时页面上的会话是子代理的，这几样照主会话这一刻的（[mainSession]）。
 * 和上一份一样的（出字时多半是）不重组。
 */
private data class SideView(
    val main: String?,
    val viewing: String?,
    val cwd: String,
    val running: Boolean,
    val loop: LoopState?,
    val files: List<SideFacts.Changed>,
) {
    companion object {
        fun of(s: OpenSession): SideView = SideView(s.sessionId, null, s.cwd, s.running, s.loop, SideFacts.changed(s.items))
    }
}

@Composable
private fun SideBody(side: SideState, engine: Engine, onOutput: (String, String) -> Unit, onLoop: (LoopState) -> Unit) {
    val flow = remember(engine) { engine.open.map { o -> o.agent?.let { it.parent to it.job } to (if (o.agent == null) SideView.of(o) else null) }.distinctUntilChanged().flowOn(Dispatchers.Default) }
    val (peek, own) = flow.collectAsState(remember(engine) { engine.open.value.let { o -> o.agent?.let { it.parent to it.job } to (if (o.agent == null) SideView.of(o) else null) } }).value
    val list by engine.jobs.collectAsState()
    // 看着子代理：照主会话这一刻的取（列表变了再取一次：主会话那边做完了一步、派了新的）
    val main by produceState<SideView?>(null, peek, list) {
        value = peek?.let { (_, job) -> SideView.of(engine.mainSession()).copy(viewing = job) }
    }
    val v = own ?: main ?: return
    val owner = v.main ?: return
    val tree = remember(owner, list) { SideTasks.tree(owner, list) }
    val rows = remember(tree, side.collapsed, side.expanded, side.doneOpen) { SideTasks.rows(tree, side.collapsed, side.expanded, side.doneOpen) }
    // 「N 个运行中」连孙辈一起数（miyu-web `counts`）
    val running = SideTasks.runningOf(tree)
    val stopAll = JobsView.stopAllShown(v.running, list, v.loop != null)
    // 停下了的不再灰着；全部停止等这一轮、任务都停完（这一轮停下是在列表以外的，一起看），最多等 STOP_WAIT_MS（miyu-web `stopAll` 的 `cap`）
    LaunchedEffect(tree, v.running, side.stoppingAllSince) {
        val live = SideTasks.flat(tree).filter { it.job.running }.map { it.key }.toSet()
        if (side.stopping.any { it !in live }) side.stopping = side.stopping.filter { it in live }.toSet()
        if (side.stoppingAllSince != null && live.isEmpty() && !v.running) side.stoppingAllSince = null
    }
    LaunchedEffect(side.stoppingAllSince) {
        val since = side.stoppingAllSince ?: return@LaunchedEffect
        delay((since + STOP_WAIT_MS - System.currentTimeMillis()).coerceAtLeast(0))
        side.stoppingAllSince = null
        side.stopping = emptySet()
    }
    var asking by remember { mutableStateOf<SideTasks.Node?>(null) }
    var askingAll by remember { mutableStateOf(false) }
    var diff by remember { mutableStateOf<Pair<String, List<ChatItem>>?>(null) }
    val scope = rememberCoroutineScope()
    val on = TaskActions(
        open = { job: Job ->
            when {
                job.kind == JobKind.AGENT && job.job == v.viewing -> side.close()
                engine.canViewAgent(job) -> {
                    // 侧边栏盖在对话上：先收起再切进去看；回到这个主会话时开回来（[SideState.reopenFor]）
                    side.reopenFor = owner
                    side.close()
                    engine.viewAgent(job.job)
                }
                else -> onOutput(owner, job.job)
            }
        },
        stop = { job -> asking = SideTasks.Node(job, owner) },
        loop = { v.loop?.let(onLoop) },
    )
    val state = rememberLazyListState()
    LaunchedEffect(side.focusTick) {
        val at = when (side.focus) {
            SideCard.TASKS -> 0
            SideCard.FILES -> 1
            null -> -1
        }
        if (at >= 0) state.scrollToItem(at)
    }
    val hasTasks = tree.isNotEmpty() || v.loop != null
    val showFiles = v.files.isNotEmpty() || side.focus == SideCard.FILES
    val c = LocalLm.current
    // 顶上一行：右边收起的按钮（miyu-web 盖在上面时的 `side-head`、`side-close`），不跟着卡片滚
    Row(Modifier.fillMaxWidth().padding(top = 4.dp, end = 4.dp, bottom = 2.dp), horizontalArrangement = Arrangement.End) {
        IconButton(onClick = side::close, modifier = Modifier.testTag("side_close")) {
            Icon(DrawerIcons.X, stringResource(R.string.side_close), tint = c.dim)
        }
    }
    LazyColumn(state = state, modifier = Modifier.fillMaxWidth().testTag("side_list")) {
        item(key = "tasks") {
            SideCardShell(
                shown = hasTasks,
                title = stringResource(R.string.jobs_title),
                tag = "side_tasks",
                maxRows = TASK_ROWS,
                folded = SideCard.TASKS in side.folded,
                onFold = { side.fold(SideCard.TASKS) },
                head = {
                    if (running > 0) CardCount(stringResource(R.string.jobs_count_running, running), tag = "side_tasks_count") else Spacer(Modifier.weight(1f))
                    val all = side.stoppingAllSince != null
                    if (stopAll || all) {
                        TextButton(onClick = { askingAll = true }, enabled = !all, modifier = Modifier.testTag("side_stop_all")) {
                            Text(
                                stringResource(if (all) R.string.side_stopping_all else R.string.jobs_stop_all),
                                style = CardSmall,
                                color = if (all) c.faint else c.dim,
                                maxLines = 1,
                                modifier = Modifier.onLine(rememberLineSlot(CardSmall)),
                            )
                        }
                    }
                },
            ) {
                TasksCardBody(rows, v.loop, v.viewing, side.stopping, moving = side.target, side, on)
            }
        }
        item(key = "files") {
            SideCardShell(
                shown = showFiles,
                title = stringResource(R.string.side_files),
                tag = "side_files",
                maxRows = FILE_ROWS,
                folded = SideCard.FILES in side.folded,
                onFold = { side.fold(SideCard.FILES) },
                head = { if (v.files.isNotEmpty()) FilesHead(v.files) else Spacer(Modifier.weight(1f)) },
            ) {
                FilesCardBody(v.files, v.cwd, side) { path ->
                    scope.launch { diff = path to (if (peek != null) engine.mainSession().items else engine.open.value.items) }
                }
            }
        }
        // 一张卡都没露：同卡片的样子写一句暗字（miyu-web `.dash-empty`）
        item(key = "empty") {
            val ms = if (reducedMotion()) 0 else Tl.FOLD_MS
            AnimatedVisibility(!hasTasks && !showFiles, enter = fadeIn(tween(ms)), exit = fadeOut(tween(ms))) { EmptyCard() }
        }
        item(key = "end") { Spacer(Modifier.height(16.dp)) }
    }
    asking?.let { node ->
        val job = node.job
        AskDialog(
            title = stringResource(if (job.kind == JobKind.AGENT) R.string.jobs_stop_agent_title else R.string.jobs_stop_command_title),
            text = JobsView.short(JobsView.headline(job)) + "\n\n" + stringResource(R.string.jobs_stop_effect),
            confirm = stringResource(R.string.jobs_stop),
            danger = true,
            dismiss = stringResource(R.string.jobs_keep),
            onConfirm = {
                asking = null
                side.stopping = side.stopping + node.key
                engine.stopJob(node.owner, job.job)
            },
            onDismiss = { asking = null },
        )
    }
    if (askingAll) {
        AskDialog(
            title = stringResource(R.string.jobs_stop_all_title),
            text = stringResource(if (v.loop != null) R.string.jobs_stop_all_effect_loop else R.string.jobs_stop_all_effect),
            confirm = stringResource(R.string.jobs_stop_all),
            danger = true,
            dismiss = stringResource(R.string.jobs_keep),
            onConfirm = {
                askingAll = false
                // 一下子全都标成在停（miyu-web `stopAll`）；全停完或者等够 STOP_WAIT_MS 放开
                side.stopping = side.stopping + SideTasks.stoppable(tree).map { it.key }
                side.stoppingAllSince = System.currentTimeMillis()
                engine.stopEverything(owner)
            },
            onDismiss = { askingAll = false },
        )
    }
    diff?.let { (p, items) -> FileDiffPage(p, v.cwd, items, onDismiss = { diff = null }) }
}

/** 一张卡都没露时那一句（miyu-web `.dash-empty`：同卡片的底、圆角、细边，暗字）。 */
@Composable
private fun EmptyCard() {
    val shape = RoundedCornerShape(12.dp)
    Text(
        stringResource(R.string.side_empty),
        color = LocalLm.current.faint,
        style = CardText,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp)
            .background(cardColor(), shape)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f), shape)
            .padding(14.dp)
            .testTag("side_empty"),
    )
}
