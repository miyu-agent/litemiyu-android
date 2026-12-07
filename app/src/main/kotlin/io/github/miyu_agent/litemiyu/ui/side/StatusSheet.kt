package io.github.miyu_agent.litemiyu.ui.side

import io.github.miyu_agent.litemiyu.ui.WindowFit
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.dp
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.engine.Engine
import io.github.miyu_agent.litemiyu.ui.chat.Follower
import io.github.miyu_agent.litemiyu.ui.chat.SmallStyle
import io.github.miyu_agent.litemiyu.ui.settings.DialogTags
import io.github.miyu_agent.litemiyu.ui.sheets.LocalSessionActions
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** 状态面板里的几段，照终端侧边栏的先后（`lm2-ui/src/ui/sidebar/parts.rs` 的 `all`，去掉文件修改、最近会话）。 */
enum class StatusPart { SESSION, WORKSPACE, CONTEXT, USAGE, JUMPS }

/**
 * 这个会话的状态（docs/02 第二十节；项目主人 2026-12-05：「status 点 footer 打开的面板里有就行」）：点输入框下面那一行用量打开的底部面板
 * （M3 的底部面板，同换模型、循环详情的那一种；12-04 以前的「这个会话」面板的样子），里面是 12-04 那一版放在右侧边栏里的几段，内容和字
 * 不变（照终端的侧边栏）：会话（名字、短编号、预设、重命名、导出）、工作区（目录、更换工作目录、文件权限）、上下文、用量、跳转消息。
 * 数都从正在看的会话的状态（`Engine.open`）取，同用量那一行。比屏幕高的在面板里滚。
 *
 * [jumps] 为真（加号菜单里的「跳转消息」）时打开就滚到那一段；点一句跳过去、面板收起（[onJump]）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StatusSheet(
    engine: Engine,
    follower: Follower?,
    canChangeDir: Boolean,
    noFileAccess: Boolean,
    jumps: Boolean,
    onJump: (String) -> Unit,
    onPickDir: () -> Unit,
    onGrantFiles: () -> Unit,
    onDismiss: () -> Unit,
    onPresets: (() -> Unit)? = null,
) {
    val factsFlow = remember(engine) { engine.open.map(SideFacts::of).distinctUntilChanged().flowOn(Dispatchers.Default) }
    val f by factsFlow.collectAsState(remember(engine) { SideFacts.of(engine.open.value) })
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
    // 先开到半屏（M3 的 partially expanded，同别的底部面板一样上面露着遮罩、点了就关），往上拖到满（2026-12-07，原来一开就顶到状态栏）。
    // 从加号菜单「跳转消息」开的直接开到满：那一段在最后，半屏时它落在屏幕下面看不见（帮手一百一十一在模拟器上看过）
    val sheetState = rememberBottomSheetState(
        SheetValue.Hidden,
        if (jumps) setOf(SheetValue.Hidden, SheetValue.Expanded) else setOf(SheetValue.Hidden, SheetValue.PartiallyExpanded, SheetValue.Expanded),
    )
    val scope = rememberCoroutineScope()
    // 先把面板收下去再做（换页、跳过去不和面板的过渡一起动）
    val after: (() -> Unit) -> Unit = { then -> scope.launch { sheetState.hide(); onDismiss(); then() } }
    val actions = LocalSessionActions.current
    val on = remember(actions, onPresets != null) {
        SideActions(
            rename = actions?.rename,
            export = { id -> actions?.export?.invoke(id) },
            copyId = { id -> actions?.copyId?.invoke(id) },
            pickDir = { after(onPickDir) },
            grantFiles = { after(onGrantFiles) },
            jump = { key -> after { onJump(key) } },
            presets = onPresets?.let { open -> { after(open) } },
        )
    }
    var allSaid by remember { mutableStateOf(false) }
    val parts = buildList {
        add(StatusPart.SESSION)
        add(StatusPart.WORKSPACE)
        if (hasContext(f)) add(StatusPart.CONTEXT)
        if (hasUsage(f)) add(StatusPart.USAGE)
        if (f.said.isNotEmpty() || jumps) add(StatusPart.JUMPS)
    }
    val list = rememberLazyListState()
    // 面板升起来以后再滚（升的时候里面的列表还在排，先滚会停在半路）
    LaunchedEffect(jumps) {
        if (!jumps) return@LaunchedEffect
        snapshotFlow { sheetState.currentValue }.first { it == SheetValue.Expanded }
        withFrameNanos { }
        parts.indexOf(StatusPart.JUMPS).takeIf { it >= 0 }?.let { list.scrollToItem(it) }
    }
    ModalBottomSheet(contentWindowInsets = { WindowFit.sheetInsets }, onDismissRequest = onDismiss, modifier = DialogTags.testTag("status_sheet"), sheetState = sheetState) {
        LazyColumn(state = list, modifier = Modifier.fillMaxWidth().leaveTop().padding(bottom = 16.dp).testTag("status_list")) {
            for (p in parts) {
                item(key = p.name) {
                    Column(Modifier.padding(start = 20.dp, end = 12.dp)) {
                        when (p) {
                            StatusPart.SESSION -> SessionPart(f, on)
                            StatusPart.WORKSPACE -> WorkspacePart(f, canChangeDir, noFileAccess, on)
                            StatusPart.CONTEXT -> ContextPart(f)
                            StatusPart.USAGE -> UsagePart(f)
                            StatusPart.JUMPS -> {
                                Title(stringResource(R.string.jump_to))
                                if (f.said.isEmpty()) {
                                    Text(stringResource(R.string.no_messages), color = LocalLm.current.dim, style = SmallStyle, modifier = Modifier.padding(vertical = 4.dp))
                                }
                                JumpRows(f.said, current, allSaid, onAll = { allSaid = true }, onJump = on.jump)
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * 满开时里面这一列最高多少（不算把手）：同换模型的面板最高的时候（标题 19dp、搜索框 60dp、列表最多 420dp、思考程度那一行 48dp、上下的空，
 * 约 576dp；帮手一百一十一在模拟器上照它的各段量的），满开时两个面板顶到同一个高度，上面露着同样一截遮罩（点了就关）。
 * 屏幕矮（横屏、分屏）到放不下时，顶上至少留 [MIN_SCRIM] 的遮罩。
 */
private val MAX_LIST = 576.dp
private val MIN_SCRIM = 56.dp

/** 量的时候最高 [MAX_LIST]，并且比面板能给的高至少矮 [MIN_SCRIM]；内容少的照内容。 */
private fun Modifier.leaveTop(): Modifier = layout { m, c ->
    val cap = if (c.hasBoundedHeight) minOf(MAX_LIST.roundToPx(), c.maxHeight - MIN_SCRIM.roundToPx()).coerceAtLeast(0) else MAX_LIST.roundToPx()
    val p = m.measure(c.copy(minHeight = c.minHeight.coerceAtMost(cap), maxHeight = cap))
    layout(p.width, p.height) { p.place(0, 0) }
}
