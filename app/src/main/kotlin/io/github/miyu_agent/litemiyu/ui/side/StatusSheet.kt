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
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import io.github.miyu_agent.litemiyu.engine.Engine
import io.github.miyu_agent.litemiyu.ui.settings.DialogTags
import io.github.miyu_agent.litemiyu.ui.sheets.LocalSessionActions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * 状态面板里的几段，照终端侧边栏的先后（`lm2-ui/src/ui/sidebar/parts.rs` 的 `all`，去掉文件修改、最近会话、跳转消息）。跳转消息是自己的
 * 面板（[JumpSheet]；项目主人 2026-12-09：「跳转消息的列表不应该和status放一起」）。
 */
enum class StatusPart { SESSION, WORKSPACE, CONTEXT, USAGE }

/**
 * 这个会话的状态（docs/02 第二十节；项目主人 2026-12-05：「status 点 footer 打开的面板里有就行」）：点输入框下面那一行用量打开的底部面板
 * （M3 的底部面板，同换模型、循环详情的那一种；12-04 以前的「这个会话」面板的样子），里面是 12-04 那一版放在右侧边栏里的几段，内容和字
 * 不变（照终端的侧边栏）：会话（名字、短编号、预设、重命名、导出）、工作区（目录、更换工作目录、文件权限）、上下文、用量。
 * 数都从正在看的会话的状态（`Engine.open`）取，同用量那一行。比屏幕高的在面板里滚。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StatusSheet(
    engine: Engine,
    canChangeDir: Boolean,
    noFileAccess: Boolean,
    onPickDir: () -> Unit,
    onGrantFiles: () -> Unit,
    onDismiss: () -> Unit,
    onPresets: (() -> Unit)? = null,
) {
    val factsFlow = remember(engine) { engine.open.map(SideFacts::of).distinctUntilChanged().flowOn(Dispatchers.Default) }
    val f by factsFlow.collectAsState(remember(engine) { SideFacts.of(engine.open.value) })
    // 先开到半屏（M3 的 partially expanded，同别的底部面板一样上面露着遮罩、点了就关），往上拖到满（2026-12-07，原来一开就顶到状态栏）。
    val sheetState = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.PartiallyExpanded, SheetValue.Expanded))
    val scope = rememberCoroutineScope()
    // 先把面板收下去再做（换页不和面板的过渡一起动）
    val after: (() -> Unit) -> Unit = { then -> scope.launch { sheetState.hide(); onDismiss(); then() } }
    val actions = LocalSessionActions.current
    val on = remember(actions, onPresets != null) {
        SideActions(
            rename = actions?.rename,
            export = { id -> actions?.export?.invoke(id) },
            copyId = { id -> actions?.copyId?.invoke(id) },
            pickDir = { after(onPickDir) },
            grantFiles = { after(onGrantFiles) },
            presets = onPresets?.let { open -> { after(open) } },
        )
    }
    val parts = buildList {
        add(StatusPart.SESSION)
        add(StatusPart.WORKSPACE)
        if (hasContext(f)) add(StatusPart.CONTEXT)
        if (hasUsage(f)) add(StatusPart.USAGE)
    }
    val list = rememberLazyListState()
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
                        }
                    }
                }
            }
        }
    }
}
