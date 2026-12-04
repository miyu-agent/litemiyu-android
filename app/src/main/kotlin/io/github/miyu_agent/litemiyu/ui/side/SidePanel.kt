package io.github.miyu_agent.litemiyu.ui.side

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import io.github.miyu_agent.litemiyu.ui.chat.Follower
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.DrawerDefaults
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import io.github.miyu_agent.litemiyu.acp.SessionInfo
import io.github.miyu_agent.litemiyu.engine.Engine
import io.github.miyu_agent.litemiyu.engine.Listed
import io.github.miyu_agent.litemiyu.engine.SessionActivity
import io.github.miyu_agent.litemiyu.engine.refreshSessions
import io.github.miyu_agent.litemiyu.engine.switchTo
import io.github.miyu_agent.litemiyu.ui.chat.SmallStyle
import io.github.miyu_agent.litemiyu.ui.sheets.FileDiffPage
import io.github.miyu_agent.litemiyu.ui.sheets.LocalSessionActions
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map

/**
 * 右侧边栏（docs/02 第十八节；终端的侧边栏 `lm2-ui/src/ui/sidebar.rs`，开合照 miyu-web `side.js` 窗口不够宽时的 `overlay`）：从右边滑出来，
 * 盖在对话页上面、不推正文；点外面、返回键、收起的按钮、往右拖着收起。和左边的会话抽屉对称：同一个面板（`ModalDrawerSheet` 换成从右边
 * 出，圆角在左边）、同样的宽、遮罩、开合的过渡和门槛（[SideState]）。收着时一个节点都不组合，开着时只在会话的状态真的变了的那几样上重组
 * （[SideFacts] 比一下，出字时多半一样）。
 *
 * [follower] 是对话页消息列表的跟随器（算「当前这一句」，同往上翻时钉住的那句话 `PinnedSaid` 的量法）；[onJump] 跳到那一句。
 */
@Composable
fun SidePanel(
    side: SideState,
    engine: Engine,
    follower: Follower?,
    canChangeDir: Boolean,
    noFileAccess: Boolean,
    onJump: (String) -> Unit,
    onPickDir: () -> Unit,
    onGrantFiles: () -> Unit,
) {
    if (!side.shown) return
    BackHandler(side.target) { side.close() }
    Overlay(side) { SideBody(side, engine, follower, canChangeDir, noFileAccess, onJump, onPickDir, onGrantFiles) }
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
            // 从右边出：面板在 RTL 里排（贴右边、圆角在左边、让开右边的系统栏），里面的字照常从左往右
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                ModalDrawerSheet(Modifier.graphicsLayer { translationX = (1f - side.fraction) * widthPx }) {
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) { content() }
                }
            }
        }
    }
}

@Composable
private fun SideBody(
    side: SideState,
    engine: Engine,
    follower: Follower?,
    canChangeDir: Boolean,
    noFileAccess: Boolean,
    onJump: (String) -> Unit,
    onPickDir: () -> Unit,
    onGrantFiles: () -> Unit,
) {
    val factsFlow = remember(engine) { engine.open.map(SideFacts::of).distinctUntilChanged().flowOn(Dispatchers.Default) }
    val f by factsFlow.collectAsState(remember(engine) { SideFacts.of(engine.open.value) })
    val sessions by engine.sessions.collectAsState()
    val activity by engine.activity.collectAsState()
    // 打开时重取会话列表（同左边的抽屉）
    LaunchedEffect(engine) { engine.refreshSessions() }
    val recent = remember(sessions, activity, f.sessionId, f.title, f.cwd, f.spoke) {
        val busy = activity.filterValues { it.busy }.keys
        SideRecent.rows(Listed.visible(sessions, f.sessionId, f.spoke, busy), f.sessionId, f.title, f.cwd)
    }
    // 当前这一句：在最底下是最后一句；往上翻着的是屏幕上看得见的最上面那一项往前最近的一句。列表上面多排了一截（跟随器的
    // extendPx），看得见的照 PinnedSaid 的量法算
    val topAt by remember(follower) {
        derivedStateOf {
            val fl = follower ?: return@derivedStateOf null
            val state = fl.state
            if (!state.canScrollBackward) return@derivedStateOf null
            val info = state.layoutInfo
            val at = HashMap<Any, Int>()
            engine.open.value.items.forEachIndexed { i, it -> at[it.key] = i }
            val rows = info.visibleItemsInfo.mapNotNull { r -> at[r.key]?.let { SideLists.Row(it, r.offset, r.size) } }
            SideLists.topRow(rows, info.viewportEndOffset - info.viewportStartOffset - fl.extendPx, fl.shown.floatValue)
        }
    }
    val current = remember(f.said, topAt) { SideLists.current(f.said, topAt) }
    var diffOf by remember { mutableStateOf<String?>(null) }
    val actions = LocalSessionActions.current
    val on = remember(side, engine, actions, onJump, onPickDir, onGrantFiles) {
        SideActions(
            close = side::close,
            rename = actions?.rename,
            export = { id -> actions?.export?.invoke(id) },
            copyId = { id -> actions?.copyId?.invoke(id) },
            // 换页以前先收起（不和换页的过渡一起动）
            pickDir = { side.snapClosed(); onPickDir() },
            grantFiles = { side.snapClosed(); onGrantFiles() },
            jump = { key -> side.close(); onJump(key) },
            file = { path -> diffOf = path },
            session = { info: SessionInfo -> if (info.sessionId == engine.open.value.sessionId || engine.switchTo(info)) side.close() },
        )
    }
    SideContent(f, recent, activity, moving = side.target, current, side.focus, side.focusTick, canChangeDir, noFileAccess, on)
    diffOf?.let { p -> FileDiffPage(p, f.cwd, engine.open.value.items, onDismiss = { diffOf = null }) }
}

/**
 * 侧边栏里的几段（照终端的先后：会话、工作区、上下文、用量、跳转消息、文件修改、最近会话），比屏幕高的在里面滚。没东西的段不画
 * （终端：上下文、用量是 0 的，没说过话、没改过文件的）；从加号菜单开到「跳转消息」「文件修改」而那一段是空的，照样画小标题和
 * 「还没有……」那一句（终端 `/jump`、`/files` 空的时候的话）。[focus] 每开一次（[focusTick]）滚到那一段。
 */
@Composable
fun SideContent(
    f: SideFacts,
    recent: List<SideRecent.Row>,
    activity: Map<String, SessionActivity>,
    moving: Boolean,
    current: String?,
    focus: SideSection?,
    focusTick: Int,
    canChangeDir: Boolean,
    noFileAccess: Boolean,
    on: SideActions,
    state: LazyListState = rememberLazyListState(),
) {
    var allSaid by remember { mutableStateOf(false) }
    var allFiles by remember { mutableStateOf(false) }
    val parts = buildList {
        add(SideSection.SESSION)
        add(SideSection.WORKSPACE)
        if (hasContext(f)) add(SideSection.CONTEXT)
        if (hasUsage(f)) add(SideSection.USAGE)
        if (f.said.isNotEmpty() || focus == SideSection.JUMPS) add(SideSection.JUMPS)
        if (f.files.isNotEmpty() || focus == SideSection.FILES) add(SideSection.FILES)
        if (recent.isNotEmpty()) add(SideSection.RECENT)
    }
    LaunchedEffect(focusTick) {
        val at = focus?.let(parts::indexOf) ?: -1
        if (at >= 0) state.scrollToItem(at)
    }
    LazyColumn(state = state, modifier = Modifier.fillMaxWidth().testTag("side_list")) {
        for (p in parts) {
            item(key = p.name) {
                androidx.compose.foundation.layout.Column(Modifier.padding(start = 20.dp, end = 8.dp)) {
                    when (p) {
                        SideSection.SESSION -> SessionPart(f, on)
                        SideSection.WORKSPACE -> WorkspacePart(f, canChangeDir, noFileAccess, on)
                        SideSection.CONTEXT -> ContextPart(f)
                        SideSection.USAGE -> UsagePart(f)
                        SideSection.JUMPS -> {
                            Title(stringResource(R.string.jump_to))
                            if (f.said.isEmpty()) Empty(stringResource(R.string.no_messages))
                            JumpRows(f.said, current, allSaid, onAll = { allSaid = true }, onJump = on.jump)
                        }
                        SideSection.FILES -> {
                            Title(stringResource(R.string.changed_files))
                            if (f.files.isEmpty()) Empty(stringResource(R.string.no_changed_files))
                            FileRows(f.files, f.cwd, allFiles, onAll = { allFiles = true }, onFile = on.file)
                        }
                        SideSection.RECENT -> {
                            Title(stringResource(R.string.side_recent))
                            RecentRows(recent, activity, moving) { on.session(it.info) }
                        }
                    }
                }
            }
        }
        item(key = "end") { Box(Modifier.padding(bottom = 24.dp)) }
    }
}

@Composable
private fun Empty(text: String) {
    Text(text, color = LocalLm.current.dim, style = SmallStyle, modifier = Modifier.padding(vertical = 4.dp))
}
