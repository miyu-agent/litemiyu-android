package io.github.miyu_agent.litemiyu.ui.side

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.engine.Engine
import io.github.miyu_agent.litemiyu.ui.WindowFit
import io.github.miyu_agent.litemiyu.ui.chat.Follower
import io.github.miyu_agent.litemiyu.ui.chat.SmallStyle
import io.github.miyu_agent.litemiyu.ui.settings.DialogTags
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * 跳转消息（docs/02 第二十节；项目主人 2026-12-09：「跳转消息的列表不应该和status放一起」）：「＋」菜单里的「跳转消息」、`/jump` 打开的
 * 底部面板，自己一个，不再是状态面板里的一段。上面一行小标题「跳转消息」（同换模型、换预设面板的标题），下面是你说过的话（[JumpRows]：
 * 最近 8 句、「更早的 N 条」点了全列、当前这一句打头「›」），点一句：面板收起、跳过去（[onJump]）。没说过话的写「这个会话里还没有你发过的消息」。
 * 面板的样子同换模型、换预设：一开就到满（内容的高），最高和状态面板一样（[leaveTop]），比它高的在面板里滚。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun JumpSheet(engine: Engine, follower: Follower?, onJump: (String) -> Unit, onDismiss: () -> Unit) {
    val c = LocalLm.current
    val saidFlow = remember(engine) { engine.open.map { SideFacts.of(it).said }.distinctUntilChanged().flowOn(Dispatchers.Default) }
    val said by saidFlow.collectAsState(remember(engine) { SideFacts.of(engine.open.value).said })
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
    val current = remember(said, topAt) { SideLists.current(said, topAt) }
    val sheetState = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded))
    val scope = rememberCoroutineScope()
    // 先把面板收下去再跳（跳过去不和面板的过渡一起动）
    val jump: (String) -> Unit = { key -> scope.launch { sheetState.hide(); onDismiss(); onJump(key) } }
    var all by remember { mutableStateOf(false) }
    ModalBottomSheet(contentWindowInsets = { WindowFit.sheetInsets }, onDismissRequest = onDismiss, modifier = DialogTags.testTag("jump_sheet"), sheetState = sheetState) {
        Column(Modifier.fillMaxWidth().leaveTop().padding(bottom = 16.dp)) {
            Text(stringResource(R.string.jump_to), color = c.dim, style = SmallStyle, modifier = Modifier.padding(horizontal = 20.dp))
            Column(
                Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 12.dp, top = 4.dp).testTag("jump_list"),
            ) {
                if (said.isEmpty()) {
                    Text(stringResource(R.string.no_messages), color = c.dim, style = SmallStyle, modifier = Modifier.padding(vertical = 4.dp))
                }
                JumpRows(said, current, all, onAll = { all = true }, onJump = jump)
            }
        }
    }
}
