package io.github.miyu_agent.litemiyu.ui.side

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.clickable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import io.github.miyu_agent.litemiyu.ui.chat.touchAtLeast
import io.github.miyu_agent.litemiyu.ui.chat.touchContent
import io.github.miyu_agent.litemiyu.ui.onLine
import io.github.miyu_agent.litemiyu.ui.rememberLineSlot
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.acp.SpokenLine
import io.github.miyu_agent.litemiyu.engine.CoreStatus
import io.github.miyu_agent.litemiyu.engine.Engine
import io.github.miyu_agent.litemiyu.engine.reach
import io.github.miyu_agent.litemiyu.engine.spoken
import io.github.miyu_agent.litemiyu.ui.WindowFit
import io.github.miyu_agent.litemiyu.ui.chat.Follower
import io.github.miyu_agent.litemiyu.ui.chat.SmallStyle
import io.github.miyu_agent.litemiyu.ui.settings.DialogTags
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 跳转消息（docs/02 第二十节；项目主人 2026-12-09：「跳转消息的列表不应该和status放一起」）：「＋」菜单里的「跳转消息」、`/jump` 打开的
 * 底部面板，自己一个，不再是状态面板里的一段。上面一行小标题「跳转消息」（同换模型、换预设面板的标题），下面是你说过的话（[JumpRows]：
 * 最近 8 句、「更早的 N 条」点了全列、当前这一句打头「›」），点一句：面板收起、跳过去（[onJump]）。没说过话的写「这个会话里还没有你发过的消息」。
 * 面板的样子同换模型、换预设：一开就到满（内容的高），最高和状态面板一样（[leaveTop]），比它高的在面板里滚。
 *
 * 分段载入的会话（核心带 history，docs/02 第三十一节）：列表照核心列的你说过的每一句（[spoken]，没载入的也在；只有附件的写「N 个附件」，同顶上
 * 钉着的那一句）。点了还没载入的一句：面板里写「正在载入到这一句为止的消息…」、可以取消，取到了（接在前面，窗口一直连着到最新）再收面板、跳过去，
 * 落的位置和跳到已经载入的一样。核心的列表还没到、取不成时照手里的行列。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun JumpSheet(engine: Engine, follower: Follower?, onJump: (String) -> Unit, onDismiss: () -> Unit) {
    val c = LocalLm.current
    val saidFlow = remember(engine) { engine.open.map { SideFacts.of(it).said }.distinctUntilChanged().flowOn(Dispatchers.Default) }
    val said by saidFlow.collectAsState(remember(engine) { SideFacts.of(engine.open.value).said })
    val core by engine.core.collectAsState()
    var spoken by remember { mutableStateOf<List<SpokenLine>?>(null) }
    if ((core as? CoreStatus.Ready)?.history == true) LaunchedEffect(engine) { spoken = engine.spoken() }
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
    val lines = spoken
    // 分段载入的列表：一句一项，key 是它在核心列表里第几句（[SideFacts.Said.at] 同）
    val attachWord = lines?.let { l -> l.map { if (it.text.isBlank()) pluralStringResource(R.plurals.attach_count, it.attachments, it.attachments) else it.text } }
    val rows = if (lines != null && attachWord != null) lines.mapIndexed { i, it -> SideFacts.Said("s$i", attachWord[i], i) } else said
    val current = if (lines != null) {
        remember(lines, topAt) { SideLists.currentSpoken(lines, engine.open.value.items, topAt)?.let { "s$it" } }
    } else {
        remember(said, topAt) { SideLists.current(said, topAt) }
    }
    val sheetState = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded))
    val scope = rememberCoroutineScope()
    // 先把面板收下去再跳（跳过去不和面板的过渡一起动）
    val jump: (String) -> Unit = { key -> scope.launch { sheetState.hide(); onDismiss(); onJump(key) } }
    var reaching by remember { mutableStateOf<Job?>(null) }
    var reachFailed by remember { mutableStateOf(false) }
    val pick: (String) -> Unit = pick@{ key ->
        val line = lines?.getOrNull(key.removePrefix("s").toIntOrNull() ?: -1) ?: return@pick jump(key)
        reaching?.cancel()
        reachFailed = false
        reaching = scope.launch {
            val got = engine.reach(line)
            if (got == null) {
                reachFailed = true
                reaching = null
                return@launch
            }
            // 接上的行进了列表（页面排进去了）再跳：跳的时候照列表里第几行算
            val n = engine.open.value.items.size
            follower?.let { f -> withTimeoutOrNull(2_000) { snapshotFlow { f.state.layoutInfo.totalItemsCount }.first { it > n } } }
            reaching = null
            jump(got)
        }
    }
    var all by remember { mutableStateOf(false) }
    ModalBottomSheet(contentWindowInsets = { WindowFit.sheetInsets }, onDismissRequest = onDismiss, modifier = DialogTags.testTag("jump_sheet"), sheetState = sheetState) {
        Column(Modifier.fillMaxWidth().leaveTop().padding(bottom = 16.dp)) {
            // 头一行：平常是小标题「跳转消息」；在取、没取成时换成那一句，「取消」在同一行的右端（帮手一百四十一；真机第十九轮看到原来
            // 在小标题下面插进一行，下面的列表整体往下挪一行）。一行的字放进定死的格子（[onLine]），换字、出「取消」这一行都不变高：
            // 「取消」看着是一行字，点得到的范围往上下伸到 44dp（[touchAtLeast]），不占排版
            val status = when {
                reachFailed -> stringResource(R.string.jump_reach_failed)
                reaching != null -> stringResource(R.string.jump_reaching)
                else -> null
            }
            val slot = rememberLineSlot(SmallStyle)
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp).testTag("jump_head")) {
                Text(
                    status ?: stringResource(R.string.jump_to),
                    color = if (reachFailed) c.error else c.dim,
                    style = SmallStyle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).onLine(slot).then(if (status != null) Modifier.testTag("jump_reaching") else Modifier),
                )
                if (reaching != null) {
                    Text(
                        stringResource(R.string.cancel),
                        color = c.accent,
                        style = SmallStyle.copy(fontWeight = FontWeight.SemiBold),
                        maxLines = 1,
                        modifier = Modifier
                            .padding(start = 12.dp)
                            .touchAtLeast()
                            .clickable(role = Role.Button) { reaching?.cancel(); reaching = null }
                            .touchContent()
                            .testTag("jump_cancel"),
                    )
                }
            }
            Column(
                Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 12.dp, top = 4.dp).testTag("jump_list"),
            ) {
                if (rows.isEmpty()) {
                    Text(stringResource(R.string.no_messages), color = c.dim, style = SmallStyle, modifier = Modifier.padding(vertical = 4.dp))
                }
                JumpRows(rows, current, all, onAll = { all = true }, onJump = if (lines != null) pick else jump)
            }
        }
    }
}
