package io.github.miyu_agent.litemiyu.ui.chat

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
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
import io.github.miyu_agent.litemiyu.ui.asking.AskRecordView
import io.github.miyu_agent.litemiyu.ui.LmIcons
import io.github.miyu_agent.litemiyu.ui.markdown.LocalStreaming
import io.github.miyu_agent.litemiyu.ui.Motion
import io.github.miyu_agent.litemiyu.ui.markdown.MarkdownBlock
import io.github.miyu_agent.litemiyu.ui.markdown.blockSpacing
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm
import kotlinx.coroutines.flow.StateFlow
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
    live: StateFlow<ChatItem?>,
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
    // 只在底部多出一行时要（正在长的那一行变高时，倒着排的列表本来就贴着底部，不用每次都要）。
    val bottomKey = items.lastOrNull()?.key
    val seen = remember { arrayOfNulls<String>(1) }
    // 刚发出去的一句：底部新多出来的一行是用户的话。它这一次画出来时带发送的过渡（[sentEnter]）。空会话发第一句时列表是
    // 新画的（只有这一行、这一轮在跑）；载入的历史不算。
    val fresh = bottomKey != seen[0] && items.lastOrNull() is ChatItem.User && (seen[0] != null || (items.size == 1 && running))
    val sent = if (fresh) bottomKey else null
    SideEffect {
        if (bottomKey != seen[0]) {
            seen[0] = bottomKey
            if (follow) state.requestScrollToItem(0)
        }
    }
    // 一轮在跑、还没有在长的那一行（刚发出去、核心在重试）：底部放一行转动的标记。
    val waiting = running && items.lastOrNull().let { last ->
        !(last is ChatItem.Answer && last.live) && !(last is ChatItem.Steps && last.live)
    }
    val pinner = remember(state) { Pinner(state) }
    Box(modifier.fillMaxSize()) {
        CompositionLocalProvider(LocalPinner provides pinner) {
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
                    val item = items[n - 1 - i]
                    ItemView(item, live, cwd, open, enter = item.key == sent)
                }
            }
        }
        // 「回到底部」：出现、消失时缩放加淡入淡出。
        val motion = Motion.on()
        AnimatedVisibility(
            visible = awayFromBottom,
            enter = scaleIn(Motion.spec(motion)) + fadeIn(Motion.spec(motion)),
            exit = scaleOut(Motion.spec(motion)) + fadeOut(Motion.spec(motion)),
            modifier = Modifier.align(Alignment.BottomEnd),
        ) {
            SmallFloatingActionButton(
                onClick = { scope.launch { state.animateScrollToItem(0) } },
                containerColor = LocalLm.current.panel,
                contentColor = LocalLm.current.accent,
                modifier = Modifier
                    .padding(12.dp)
                    .testTag("to_bottom"),
            ) {
                Icon(LmIcons.Down, stringResource(R.string.to_bottom))
            }
        }
    }
}

/** AI 出第一个字之前（刚发出去、核心在重试）：底部三个球（miyu-web 的 `.miyu-run`），和时间线的图标那一列对齐。 */
@Composable
private fun WaitingRow() {
    Box(
        Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, top = 10.dp, bottom = 10.dp)
            .testTag("waiting"),
    ) { WaitingDots() }
}

/**
 * 正在长的那一块：读 [live]（Engine 流式时只换它），key 对上了用它的块；只有这一行跟着重组、重排。
 * 新到的字淡入（[TextFade]，只在画的这一步做，不多排版）。
 */
@Composable
private fun LiveAnswer(item: ChatItem.Answer, live: StateFlow<ChatItem?>, modifier: Modifier) {
    val latest by live.collectAsState()
    val block = (latest as? ChatItem.Answer)?.takeIf { it.key == item.key }?.block ?: item.block
    val fade = rememberTextFade(Motion.on(), MaterialTheme.colorScheme.background)
    Box(modifier) { CompositionLocalProvider(LocalStreaming provides true) { MarkdownBlock(block, fade?.modifier ?: Modifier, onTextLayout = fade?.onLayout) } }
}

/** 在进行的那一段时间线：同 [LiveAnswer]，读 [live]，在想的字、新来的一步只让这一段重组、重排。 */
@Composable
private fun LiveSteps(item: ChatItem.Steps, live: StateFlow<ChatItem?>, cwd: String, open: SnapshotStateMap<String, Boolean>) {
    val latest by live.collectAsState()
    StepsView((latest as? ChatItem.Steps)?.takeIf { it.key == item.key } ?: item, cwd, open)
}

@Composable
private fun ItemView(
    item: ChatItem,
    live: StateFlow<ChatItem?>,
    cwd: String,
    open: SnapshotStateMap<String, Boolean>,
    enter: Boolean = false,
) {
    when (item) {
        is ChatItem.User -> UserMessage(item, Modifier.sentEnter(enter).padding(top = 8.dp))
        is ChatItem.Answer -> {
            val (top, bottom) = blockSpacing(item.block)
            val m = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, top = top, bottom = bottom)
            // 正在长的那一块不放进 SelectionContainer：可选中的字每次排版都要多做一遍选区的登记和位置的跟踪，流式时
            // 每 50 毫秒一次；长完了再包上，可以长按复制。
            if (item.live) {
                LiveAnswer(item, live, m)
            } else {
                SelectionContainer(m) { MarkdownBlock(item.block) }
            }
        }
        is ChatItem.Steps -> if (item.live) LiveSteps(item, live, cwd, open) else StepsView(item, cwd, open)
        is ChatItem.Footer -> TurnFooter(item)
        is ChatItem.Notice -> NoticeView(item)
        is ChatItem.Asked -> AskRecordView(item)
        is ChatItem.Woke -> WokeLine(item)
    }
}
