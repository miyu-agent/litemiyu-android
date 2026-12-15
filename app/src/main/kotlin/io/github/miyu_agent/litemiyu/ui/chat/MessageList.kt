package io.github.miyu_agent.litemiyu.ui.chat

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.ui.Alignment
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.engine.ChatItem
import io.github.miyu_agent.litemiyu.engine.Compacting
import io.github.miyu_agent.litemiyu.engine.Older
import io.github.miyu_agent.litemiyu.engine.Restorable
import io.github.miyu_agent.litemiyu.ui.asking.AskRecordView
import io.github.miyu_agent.litemiyu.ui.LmIcons
import io.github.miyu_agent.litemiyu.ui.markdown.LocalScrollKeep
import io.github.miyu_agent.litemiyu.ui.markdown.LocalStreaming
import io.github.miyu_agent.litemiyu.ui.Motion
import io.github.miyu_agent.litemiyu.ui.markdown.MarkdownBlock
import io.github.miyu_agent.litemiyu.ui.markdown.ScrollKeep
import io.github.miyu_agent.litemiyu.ui.markdown.blockSpacing
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * 消息列表：倒着排的 LazyColumn（第 0 行是垫空白的那一行，贴着底部）。列表的位置只由 [Follower] 管：跟着最新的时底下多出来的
 * 平滑地滑上来、变矮的上面不动；往上翻了以后看着的那几行不动，输入区上面正中出现「回到底部」。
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
    follower: Follower,
    open: SnapshotStateMap<String, Boolean>,
    modifier: Modifier = Modifier,
    compacting: Compacting? = null,
    restorable: Restorable? = null,
    onRestore: () -> Unit = {},
    older: Older? = null,
    onOlder: () -> Unit = {},
) {
    val state = follower.state
    OlderOnTop(follower, older, onOlder)
    val scope = rememberCoroutineScope()
    // 「回到底部」照 miyu-web：最新的那一行离视口下沿超过 [JUMP_AFTER] 才露（不算底下垫的空白），差一点到底时不露、不压着最后那一行的按钮
    val jumpAfter = with(LocalDensity.current) { JUMP_AFTER.roundToPx() }
    val awayFromBottom by remember(follower, jumpAfter) { derivedStateOf { follower.distanceToBottom() > jumpAfter } }
    // 列表的位置只由 [Follower] 管（docs/02 第十一节）
    follower.motion = Motion.on()
    follower.ime = LocalIme.current
    follower.extendPx = with(LocalDensity.current) { EXTEND.roundToPx() }
    ReflowOn(follower)
    val bottomKey = items.lastOrNull()?.key
    // 这个会话的列表画出来（第一次、切回来、从别的页面回来）：直接到位。切走的时候到的不算新到的（不放进场的过渡）
    remember(follower) {
        follower.attach(running)
        if (follower.lastBottom != null) follower.lastBottom = bottomKey
        Unit
    }
    LaunchedEffect(follower) { follower.drive() }
    LaunchedEffect(follower, running) { follower.turn(running) }
    DisposableEffect(follower) { onDispose { follower.detach() } }
    // 底下新多出来一行：跟着的时候排到底。倒着排时新的一行插在第 0 行，LazyColumn 会照 key 认住原来看着的那一行，看起来就不跟了。
    val seen = follower.lastBottom
    // 这一次新到的最底下那一行（列表第一次画出来时的不算）：刚发出去的一句带淡入（[sentEnter]），一轮下面那一行照一段收起的时长长出来。
    // 空会话发第一句时列表是新画的（只有这一行、这一轮在跑）；载入的历史不算。
    val newKey = if (bottomKey != seen && (seen != null || (items.size == 1 && running))) bottomKey else null
    val sent = if (newKey != null && items.lastOrNull() is ChatItem.User) newKey else null
    SideEffect {
        if (bottomKey != follower.lastBottom) {
            follower.lastBottom = bottomKey
            // 你说的话（[ChatItem.User]）这一次多了哪一句：重做、编辑以后这一轮快得一次就连回答一起到了（假模型、很快的模型），重发的那一句
            // 不在最底下，也照它落回原处（h62：原来只认最底下那一行，日志里只有 K keep、没有 K land）
            val users = items.mapNotNullTo(HashSet()) { (it as? ChatItem.User)?.key }
            val fresh = items.lastOrNull { it is ChatItem.User && it.key !in follower.lastUsers }?.key
            if (sent != null) follower.sent(sent) else if (fresh != null && follower.keeping()) follower.sent(fresh)
            follower.lastUsers = users
            // 看着的时候来的「上下文已清空」：那一行顶到最上面（载入的历史不算）
            val last = items.lastOrNull()
            if (newKey != null && last is ChatItem.Notice && last.cleared) follower.toTop(last.key)
            follower.newBottom()
        }
    }
    follower.marginPx = with(LocalDensity.current) { Follower.PIN_MARGIN_DP.dp.toPx() }
    // 长回答停在开头时第一行上面让出钉着那一条的高；视口矮到不钉（[PinnedPick.MIN_VIEW_COVERS]，横屏、分屏里键盘开着）时不让：
    // 不然 42dp 比整个视口还高，停住的那段正文第一行落在视口外面。照停住那一刻的视口定，停住以后键盘开合不再挪它（docs/02 第二十八节第 1 条）
    val pinnedPx = with(LocalDensity.current) { PINNED_DP.dp.toPx() }
    // 在写的那段正文（最后连着的几块回答的第一块）：长过视口时停在它的第一行（Follower 第 3 条）
    follower.reply = replyStart(items)
    // 开始下一步了（最底下换成在进行的一段时间线）：停住着的回到底下接着跟
    val lastSteps = (items.lastOrNull() as? ChatItem.Steps)?.takeIf { it.live }?.key
    LaunchedEffect(lastSteps) { if (lastSteps != null) follower.stepped() }
    if (MotionTrace.on) TraceFrames(follower)
    // 一轮在跑、还没有在长的那一行（刚发出去、核心在重试）：底部放一行转动的标记。
    val waiting = running && items.lastOrNull().let { last ->
        !(last is ChatItem.Answer && last.live) && !(last is ChatItem.Steps && last.live)
    }
    val pinner = remember(follower) { Pinner(follower) }
    Box(
        modifier.fillMaxSize().clipToBounds()
            .onSizeChanged { follower.pinMarginPx = PinnedPick.margin(it.height, pinnedPx) }
            // 视口的上沿在窗口里在哪：收起时被点的那一行在不在视口上面照它判（[PinLand]）
            .onPlaced { follower.viewTop = it.positionInWindow().y },
    ) {
        CompositionLocalProvider(LocalPinner provides pinner) {
            LazyColumn(
                state = state,
                reverseLayout = true,
                contentPadding = PaddingValues(top = 8.dp + EXTEND, bottom = 8.dp),
                modifier = follower.modifier()
                    .fillMaxSize()
                    .testTag("messages"),
            ) {
                // 垫在最底下的空白（[Follower]：底下变矮时上面的内容不动）；至少 1 像素，不然空着时列表认不出「在底上」
                item(key = Follower.PAD_KEY) {
                    Box(Modifier.fillMaxWidth().layout { _, c -> layout(c.maxWidth, follower.padPx.intValue + 1) {} })
                }
                // 在压缩上下文：正文末尾那一行（[CompactingRow]）代替三个球；压完换成结果那一行
                if (compacting != null) {
                    item(key = "compacting") { CompactingRow(compacting) }
                } else if (waiting) {
                    item(key = "waiting") { WaitingRow() }
                } else if (restorable != null) {
                    // 撤回以后：「已撤回 · 恢复」（[UndoneRow]），开了新的一轮就没了
                    item(key = "undone") { UndoneRow(restorable, enabled = !running, onRestore = onRestore) }
                }
                val n = items.size
                items(
                    count = n,
                    key = { items[n - 1 - it].key },
                    contentType = { items[n - 1 - it]::class },
                ) { i ->
                    val item = items[n - 1 - i]
                    ItemView(item, live, cwd, open, enter = item.key == sent, grow = item.key == newKey && item is ChatItem.Footer)
                }
                // 分段载入：最上面一行（倒着排在最后）在取更早的、取不成（点一下再取）。接上的行也接在这一头，看着的那几行不动
                if (older != null && (older.loading || older.failed != null)) item(key = OLDER_KEY) { OlderRow(older, onOlder) }
            }
        }
        // 往上翻时顶上钉着这一段对应的你说的话（[PinnedSaid]），点了跳回去
        PinnedSaid(items, follower, onJump = { key -> scope.launch { follower.jumpTo(items, key) } }, Modifier.align(Alignment.TopCenter))
        // 「回到底部」（miyu-web `composer.css` 的 `.composer-jump`）：输入区上沿正中、上面 10dp 浮一个 32dp 的圆按钮，细边、浮起的底、
        // 暗一档的箭头；进来从下面升上来、走的时候沉下去（`rise-in`、`sink-out`：淡入淡出加 4dp）。原来在右下角，压住最后一行右端的
        // 复制、重做；正中只会盖住一行字的中间，按钮都在两端。
        val motion = Motion.on()
        val rise = with(LocalDensity.current) { 4.dp.roundToPx() }
        AnimatedVisibility(
            visible = awayFromBottom,
            enter = fadeIn(Motion.spec(motion)) + slideInVertically(Motion.spec(motion)) { rise },
            exit = fadeOut(Motion.spec(motion)) + slideOutVertically(Motion.spec(motion)) { rise },
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            val c = LocalLm.current
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    // 触摸的范围 48dp，看得见的圆 32dp 的下沿离输入区 10dp
                    .padding(bottom = 2.dp)
                    .size(48.dp)
                    .clip(CircleShape)
                    .clickable(onClickLabel = stringResource(R.string.to_bottom)) { scope.launch { follower.toBottom() } }
                    .testTag("to_bottom"),
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(32.dp)
                        .shadow(2.dp, CircleShape)
                        .background(c.panel, CircleShape)
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape),
                ) {
                    Icon(LmIcons.Down, stringResource(R.string.to_bottom), tint = c.dim, modifier = Modifier.size(16.dp))
                }
            }
        }
    }
}

/** 最后连着的几块回答的第一块的 key，最后一块还在长不在长；最后一行不是回答的没有。 */
internal fun replyStart(items: List<ChatItem>): Pair<Any, Boolean>? {
    val last = items.lastOrNull() as? ChatItem.Answer ?: return null
    var k = items.size - 1
    while (k > 0 && items[k - 1] is ChatItem.Answer) k--
    return items[k].key to last.live
}

/** 最新的那一行离视口下沿超过这么多才露「回到底部」（miyu-web `layout.json` 的 `jump_after` 240）。 */
private val JUMP_AFTER = 240.dp

/** 列表上面多排的一截（[Follower.extendPx]）：内容往下滑时上沿不露空。 */
private val EXTEND = 320.dp

/** 量的时候（[MotionTrace]）每一帧记一行：列表的位移、每一行在哪、输入区的上沿、在走的过渡。会让页面一直出帧，只在量的时候开。 */
@Composable
private fun TraceFrames(follower: Follower) {
    LaunchedEffect(follower) {
        while (true) {
            withFrameNanos { t ->
                val info = follower.state.layoutInfo
                val rows = info.visibleItemsInfo.joinToString(" ") { "${it.key.toString().takeLast(10)}@${it.offset}+${it.size}" }
                MotionTrace.frame { "F t=${t / 1_000_000} ${follower.describe()} stack=${MotionTrace.bannerHeight + MotionTrace.pulseHeight} vp=${info.viewportEndOffset - info.viewportStartOffset} dock=${MotionTrace.dockTop.toInt()} act=${MotionTrace.active()} | $rows" }
                if (ThinkTrace.any()) MotionTrace.frame { ThinkTrace.line() }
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

/**
 * 一段时间线：在进行的读 [live]（同 [LiveAnswer]，在想的字、新来的一步只让这一段重组、重排），做完的用 [item]。两种都从这同一处画
 * [StepsView]：原来在进行的和做完的是两处调用，一段做完时 [StepsView] 里展开、收起的状态被扔掉、从头建，收起没有动画、一帧就没了
 * （h37 量到一帧变矮 3603 像素）。
 */
@Composable
private fun StepsAt(item: ChatItem.Steps, live: StateFlow<ChatItem?>, cwd: String, open: SnapshotStateMap<String, Boolean>) {
    val shape: ChatItem.Steps
    val growing: GrowingThought?
    if (item.live) {
        // 跟着表的拍子看一眼（[beats]，和流光、呼吸同一帧）：真模型每 10 毫秒来一段字，Engine 每 50 毫秒交一次，不跟拍时这一段的重组、
        // 重画落在表的两拍之间，帧数翻倍（docs/02 第八节第 1 条）。看的时候读最新的值。
        live.beats().value
        val now = (live.value as? ChatItem.Steps)?.takeIf { it.key == item.key } ?: item
        // 只是正在想的字变长了：这一段交上一次的同一个对象（不重组），新字经 [LocalGrowingThought] 只交给窥视、全文
        shape = remember(item.key) { SteadySteps() }.of(now)
        growing = SteadySteps.growing(now)
    } else {
        shape = item
        growing = null
    }
    // 在进行的、做完的都从这同一处画 [StepsView]（见上面）
    CompositionLocalProvider(LocalGrowingThought provides growing) { StepsView(shape, cwd, open) }
}

@Composable
private fun ItemView(
    item: ChatItem,
    live: StateFlow<ChatItem?>,
    cwd: String,
    open: SnapshotStateMap<String, Boolean>,
    enter: Boolean = false,
    grow: Boolean = false,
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
            // 代码块、表格滚到哪儿记在这一项上：长完的那一刻换成包了 SelectionContainer 的那一份、块被重新建，位置不回到开头
            val keep = remember(item.key) { ScrollKeep() }
            CompositionLocalProvider(LocalScrollKeep provides keep) {
                if (item.live) {
                    LiveAnswer(item, live, m)
                } else {
                    SelectionContainer(m) { MarkdownBlock(item.block) }
                }
            }
        }
        is ChatItem.Steps -> StepsAt(item, live, cwd, open)
        is ChatItem.Footer -> FoldIn("footer-${item.key}", animate = grow) { TurnFooter(item) }
        is ChatItem.Notice -> NoticeView(item)
        is ChatItem.Asked -> AskRecordView(item)
        is ChatItem.Woke -> WokeLine(item)
    }
}
