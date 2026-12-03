package io.github.miyu_agent.litemiyu.ui.chat

import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Icon
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.engine.ChatItem
import io.github.miyu_agent.litemiyu.ui.LmIcons
import io.github.miyu_agent.litemiyu.ui.markdown.MarkdownBlock
import io.github.miyu_agent.litemiyu.ui.markdown.blockSpacing
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 消息列表：倒着排的 LazyColumn（第 0 行贴着底部）。用户本来就在底部时，新出的字在底部长出来，看到的就是最新的；
 * 往上翻了以后看的那一行不动（LazyColumn 照 key 认住它），右下角出现「回到底部」。
 *
 * 每一行的 key 是 [ChatItem.key]：正在增长的那一行（最后一块 Markdown、正在跑的时间线）每次是新的实例，重排它自己；
 * 别的行是同一个实例，Compose 跳过。
 */
@Composable
fun MessageList(
    items: List<ChatItem>,
    cwd: String,
    running: Boolean,
    state: LazyListState,
    open: SnapshotStateMap<String, Boolean>,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    val awayFromBottom by remember { derivedStateOf { state.firstVisibleItemIndex > 0 || state.firstVisibleItemScrollOffset > 0 } }
    // 跟着新字走：用户一拖就不跟；滚动停下时停在底部的接着跟（包括点了「回到底部」）。
    var follow by remember { mutableStateOf(true) }
    LaunchedEffect(state) {
        launch { state.interactionSource.interactions.collect { if (it is DragInteraction.Start) follow = false } }
        snapshotFlow { state.isScrollInProgress }.collect { scrolling ->
            if (!scrolling) follow = state.firstVisibleItemIndex == 0 && state.firstVisibleItemScrollOffset == 0
        }
    }
    // 倒着排时，新的一行插在第 0 行，LazyColumn 会照 key 认住原来看着的那一行，看起来就不跟了：在下一次排版前要求
    // 停在第 0 行。
    SideEffect { if (follow) state.requestScrollToItem(0) }
    // 一轮在跑、还没有在长的那一行（刚发出去、核心在重试）：底部放一行转动的标记。
    val waiting = running && items.lastOrNull().let { last ->
        !(last is ChatItem.Answer && last.live) && !(last is ChatItem.Steps && last.live)
    }
    Box(modifier.fillMaxSize()) {
        LazyColumn(
            state = state,
            reverseLayout = true,
            contentPadding = PaddingValues(top = 8.dp, bottom = 8.dp),
            modifier = Modifier
                .fillMaxSize()
                .testTag("messages"),
        ) {
            if (waiting) {
                item(key = "waiting") { WaitingRow() }
            }
            val n = items.size
            items(
                count = n,
                key = { items[n - 1 - it].key },
                contentType = { items[n - 1 - it]::class },
            ) { i ->
                ItemView(items[n - 1 - i], cwd, open)
            }
        }
        if (awayFromBottom) {
            SmallFloatingActionButton(
                onClick = { scope.launch { state.animateScrollToItem(0) } },
                containerColor = LocalLm.current.panel,
                contentColor = LocalLm.current.accent,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(12.dp)
                    .testTag("to_bottom"),
            ) {
                Icon(LmIcons.Down, stringResource(R.string.to_bottom))
            }
        }
    }
}

@Composable
private fun WaitingRow() {
    val start = remember { System.currentTimeMillis() }
    var now by remember { mutableLongStateOf(start) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(1000)
            now = System.currentTimeMillis()
        }
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 28.dp, vertical = 12.dp),
    ) {
        Spinner(Modifier.size(16.dp))
        Text(
            "  " + stringResource(R.string.thinking) + " · " + Format.seconds(now - start),
            color = LocalLm.current.dim,
            style = LabelStyle,
        )
    }
}

@Composable
private fun ItemView(item: ChatItem, cwd: String, open: SnapshotStateMap<String, Boolean>) {
    when (item) {
        is ChatItem.User -> UserMessage(item, Modifier.padding(top = 8.dp))
        is ChatItem.Answer -> {
            val (top, bottom) = blockSpacing(item.block)
            SelectionContainer(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, top = top, bottom = bottom),
            ) {
                MarkdownBlock(item.block)
            }
        }
        is ChatItem.Steps -> StepsView(item, cwd, open)
        is ChatItem.Footer -> FooterView(item)
        is ChatItem.Notice -> NoticeView(item)
    }
}
