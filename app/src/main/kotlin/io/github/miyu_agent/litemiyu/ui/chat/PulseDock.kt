package io.github.miyu_agent.litemiyu.ui.chat

import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.setValue
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.zIndex
import androidx.compose.ui.layout.onGloballyPositioned
import io.github.miyu_agent.litemiyu.platform.LanguageTable
import io.github.miyu_agent.litemiyu.ui.LocalUiLanguage
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.miyu_agent.litemiyu.ui.onLine
import io.github.miyu_agent.litemiyu.ui.rememberLineSlot
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.engine.AgentRows
import io.github.miyu_agent.litemiyu.engine.ChatItem
import io.github.miyu_agent.litemiyu.engine.Hold
import io.github.miyu_agent.litemiyu.engine.MessageQueue
import io.github.miyu_agent.litemiyu.engine.Pulse
import io.github.miyu_agent.litemiyu.engine.PulseTurns
import io.github.miyu_agent.litemiyu.engine.PulseWords
import io.github.miyu_agent.litemiyu.engine.Queued
import io.github.miyu_agent.litemiyu.engine.RetryState
import io.github.miyu_agent.litemiyu.ui.LmIcons
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow

/**
 * 输入框上面的一叠（docs/02 第八节第 5 条，照 miyu-web `packages/pulse/`、`styles/dock.css`）：运行状态行，下面列着排着的话。
 *
 * - 一轮在跑时：一个带流光的词（照核心的词库和换词的规则，[Pulse]）加跟着流光轮的点 · 已经用了多久；在等人回答、确认时换成静止的
 *   「等待回答」，等的那几段不算用时。
 * - 排着的话一条一行「↳ 这句话」，点了撤回到输入框；有排着的话时右边「立即发送」（停着的时候「发送」，前面写为什么停着）。
 * - 这一叠在流里、占着地方，正文往上让（对话列表贴着底部，跟着这一叠的高度一帧一帧让，不跳）；出来、收回去高度从 0 长出来、收回去。
 * - 这一行每秒都在动：只有这一行自己重组、重画，不带着对话页。
 *
 * [items] 是对话（照它数「出过几件事」换词），[live] 是在进行的那一段（新来的一步也算一件事），[asking] 是在等人回答、确认。
 */
@Composable
fun PulseDock(
    running: Boolean,
    items: List<ChatItem>,
    live: StateFlow<ChatItem?>,
    asking: StateFlow<List<*>>,
    queue: MessageQueue,
    onWithdraw: (Queued) -> Unit,
    onSendNow: () -> Unit,
    startedAt: Long? = null,
    retry: RetryState? = null,
    editing: Boolean = false,
    onCancelEdit: () -> Unit = {},
    agents: List<AgentRows.Row> = emptyList(),
    viewingAgent: String? = null,
    onPickAgent: (String?) -> Unit = {},
    onMoreAgents: () -> Unit = {},
    loop: io.github.miyu_agent.litemiyu.acp.LoopState? = null,
    onLoop: () -> Unit = {},
    withdrawable: Boolean = true,
    talkTo: String? = null,
) {
    // 正在编辑一句（[Editor]）：最下面一行「正在编辑这一句 · 取消」，同排着的话一家；发出去时这一叠接着变成运行状态行，不收起再出来。
    // 子代理的状态行（[AgentBlock]，docs/02 第二十一节）在运行状态行下面、排着的话上面，和它们是一叠、一起出来收回
    // 开着循环（docs/02 第二十三节）：运行状态行那一行右边一格（终端 loop_tag、miyu-web loop-tag.js），没在跑时那一行只有它
    // 切进子代理、能往它说话时（[talkTo]）：那一行右边暗色写在和谁说话，同循环那一格的位置，没在跑时那一行只有它
    val shown = running || !queue.isEmpty || editing || agents.isNotEmpty() || loop != null || talkTo != null
    // 收回去的那一段照收之前最后的样子画：不然里面的行先没了，整叠一下矮一截再收（h48 量到每一轮结束时输入区上沿一帧跳 72 像素）
    val face = lastShown(shown, DockFace(running, queue, editing, startedAt, retry, agents, loop, talkTo))
    // 出来、收回去照一段收起的时长和曲线；发送时键盘在收，跟着键盘的进度走（[Unfold]，docs/02 第十一节）
    val traced = if (MotionTrace.on) Modifier.onGloballyPositioned { MotionTrace.pulseHeight = it.size.height } else Modifier
    Unfold(shown, "dock", Modifier.testTag("pulse").then(traced)) {
        // 间距在里面这一层：收起来连间距一起收掉；左边和输入框里的字对齐（框外 12dp + 框里 18dp）
        Column(Modifier.fillMaxWidth().padding(start = 30.dp, end = 16.dp, top = 6.dp, bottom = 6.dp)) {
            // 这一叠里的每一样（第一行、子代理那一块、每一条排着的话、编辑那一条）出来、收回去都是同一个过渡（[Unfold]），不一帧变完：
            // 这一叠的总高度怎么变都一帧一帧地变，正文那一头由跟随器照「底下被占掉多少」跟（docs/02 第十一节第 20 条）
            val first = face.running || face.queue.held != null || face.loop != null || face.talkTo != null
            val top = lastShown(first, face)
            // zIndex：这一行里能点的那几格（循环那一格、「立即发送」）触摸的范围往下伸进下一行时它们先接到（[touchAtLeast]）
            Unfold(first, "dock-first", Modifier.zIndex(1f)) { FirstRow(top, items, live, asking, onLoop, onSendNow) }
            val agentRows = lastShown(face.agents.isNotEmpty(), face.agents)
            Unfold(face.agents.isNotEmpty(), "dock-agents") { AgentBlock(agentRows, viewingAgent, onPickAgent, onMoreAgents) }
            val queued = rememberDockRows<Queued>()
            val listed = face.queue.items
            for (r in queued.update(listed) { it.id }) {
                key(r.key) {
                    val k = listed.indexOfFirst { it.id == r.key }
                    Unfold(r.visible, "dock-queued-${r.key}", grow = r.enter, onGone = { queued.gone(r.key) }) {
                        QueuedRow(r.item, if (k >= 0) Modifier.testTag("queued_$k") else Modifier, withdrawable) { MotionTrace.tap("withdraw #$k visible=${r.visible}"); if (r.visible) onWithdraw(r.item) }
                    }
                }
            }
            Unfold(face.editing, "dock-edit") { EditingRow(onCancelEdit) }
        }
    }
}

/** 这一叠的第一行：运行状态行（或者为什么停着），右边循环那一格、「立即发送」。 */
@Composable
private fun FirstRow(
    face: DockFace,
    items: List<ChatItem>,
    live: StateFlow<ChatItem?>,
    asking: StateFlow<List<*>>,
    onLoop: () -> Unit,
    onSendNow: () -> Unit,
) {
    val held = face.queue.held
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().heightIn(min = 24.dp)) {
        // 写着在和哪个子代理说话时运行状态行先排、不让（用时不被挤掉），那一格拿剩下的
        Box(if (face.talkTo != null) Modifier else Modifier.weight(1f)) {
            when {
                face.running -> PulseLine(items, live, asking, face.startedAt, face.retry)
                // 全部停下以后停着的（[Hold.STOPPED]）不另写一句：这一轮上面已经写着停下了，排着的和「发送」照旧露着（帮手九十六）
                held == Hold.CORE_EXITED -> Text(
                    stringResource(R.string.queue_held_exited),
                    color = LocalLm.current.warn,
                    style = QueueStyle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.onLine(rememberLineSlot(QueueStyle)),
                )
            }
        }
        face.loop?.let { LoopPill(it, onLoop) }
        face.talkTo?.let { TalkTag(it, Modifier.weight(1f)) }
        if (!face.queue.isEmpty && (face.running || held != null)) {
            Text(
                stringResource(if (face.running) R.string.send_now else R.string.send),
                color = LocalLm.current.accent,
                style = QueueStyle.copy(fontWeight = FontWeight.SemiBold),
                modifier = Modifier
                    // 触摸的范围不小于 44dp、这一行看着的高不变（同循环那一格）；字在那 44dp 里居中
                    .touchAtLeast(up = DOCK_TOUCH_UP)
                    .clickable(role = Role.Button) { MotionTrace.tap("send-now"); onSendNow() }
                    .touchContent(DOCK_TOUCH_UP)
                    .padding(start = 12.dp)
                    .testTag("send_now"),
            )
        }
    }
}

/** 这一叠里画什么（[lastShown]：收回去的那一段照收之前最后的样子）。 */
private data class DockFace(
    val running: Boolean,
    val queue: MessageQueue,
    val editing: Boolean,
    val startedAt: Long?,
    val retry: RetryState?,
    val agents: List<AgentRows.Row>,
    val loop: io.github.miyu_agent.litemiyu.acp.LoopState?,
    val talkTo: String?,
)

/**
 * 在和哪个子代理说话：暗色一行（终端输入框上边框右边的「子代理 · 名字」，`ui/input_box.rs`），靠右；运行状态行、「立即发送」先排，
 * 这一格拿剩下的宽，放不下的截掉末尾。
 */
@Composable
private fun TalkTag(tag: String, modifier: Modifier) {
    Text(
        tag,
        color = LocalLm.current.faint,
        style = QueueStyle,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        textAlign = TextAlign.End,
        modifier = modifier.padding(start = 12.dp).onLine(rememberLineSlot(QueueStyle)).testTag("talk_to"),
    )
}

/** 正在编辑一句：「✎ 正在编辑这一句」，右边「取消」（同「立即发送」的样子）。终端输入框上沿「编辑上一条 · Esc 取消」。 */
@Composable
private fun EditingRow(onCancel: () -> Unit) {
    val c = LocalLm.current
    val tc = tlColors()
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().heightIn(min = 32.dp).testTag("editing")) {
        Icon(StepIcons.Edit, null, tint = c.faint, modifier = Modifier.padding(end = 6.dp).size(14.dp))
        Text(stringResource(R.string.editing_said), color = tc.soft, style = QueueStyle, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).onLine(rememberLineSlot(QueueStyle)))
        Text(
            stringResource(R.string.edit_cancel),
            color = c.accent,
            style = QueueStyle.copy(fontWeight = FontWeight.SemiBold),
            modifier = Modifier
                // 触摸的范围不小于 44dp、看着不变（它是这一叠最下面一行，往下伸进这一叠下沿的 6dp，往上伸进上一行：它后画，先接到）
                .touchAtLeast()
                .clickable(role = Role.Button) { MotionTrace.tap("edit-cancel"); onCancel() }
                .touchContent()
                .padding(start = 12.dp, top = 6.dp, bottom = 6.dp)
                .testTag("edit_cancel"),
        )
    }
}

/**
 * 排着的一条：「↳ 这句话」，换行压成空格，放不下截掉；带着附件的写几个；行末一个暗的撤回图标。点这一行撤回到输入框。
 * 一条 44dp 高、字一行竖着居中（docs/02 第四节：一叠里挨着摞的、能点的小东西触摸不小于 44dp；一条挨着一条，触摸的范围没地方往外伸，
 * 只能把行排高），撤回的图标在这一行里，点它就是点这一行。
 */
@Composable
private fun QueuedRow(q: Queued, modifier: Modifier, withdrawable: Boolean, onWithdraw: () -> Unit) {
    val c = LocalLm.current
    val tc = tlColors()
    val flat = remember(q.text) { q.text.replace(Regex("\\s+"), " ").trim() }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = TOUCH_MIN)
            // 往子代理说的排着的（核心排着）撤不回：不能点、没有撤回的图标；行高照旧，和主会话的排着的话一家
            .then(if (withdrawable) Modifier.clickable(onClickLabel = stringResource(R.string.withdraw), role = Role.Button, onClick = onWithdraw) else Modifier),
    ) {
        // 一行里的字放进同一个定死的格子（[onLine]）：话里有表情、全角字时这一行不上下动（docs/02 第四节）
        val slot = rememberLineSlot(QueueStyle)
        Text("↳ ", color = c.faint, style = QueueStyle, modifier = Modifier.onLine(slot))
        // 只带附件、没有字的：那一格写几个附件
        val count = q.attachments.size
        val files = if (count > 0) pluralStringResource(R.plurals.attach_count, count, count) else ""
        Text(flat.ifEmpty { files }, color = tc.soft, style = QueueStyle, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).onLine(slot))
        // 带着附件的：写几个（撤回时附件回到附件区）
        if (count > 0 && flat.isNotEmpty()) {
            Text(
                files,
                color = c.faint,
                style = QueueStyle.copy(fontSize = 12.sp),
                maxLines = 1,
                modifier = Modifier.onLine(slot).padding(start = 8.dp).testTag("queued_attach"),
            )
        }
        // 撤回：一个小图标（手机没有悬停，一直露着；miyu-web 悬停时露「撤回」两个字）
        if (withdrawable) Icon(LmIcons.Undo, stringResource(R.string.withdraw), tint = c.faint, modifier = Modifier.padding(start = 10.dp).size(16.dp))
    }
}

/**
 * 运行状态行那一行：自己每 [TICK_MS] 毫秒看一眼（用时、到点换词），写出来的字变了才重组这一行（一秒一次上下）；流光和后面跟着流光轮的
 * 点只在画的时候走（[ShimmerText]，共用的 [AnimClock]），不重组。页面不在前台时不看。
 * 这一轮开始的时刻照 Engine 记的 [startedAt]（OpenSession.turnStartedAt）。
 */
@Composable
private fun PulseLine(items: List<ChatItem>, live: StateFlow<ChatItem?>, asking: StateFlow<List<*>>, startedAt: Long?, retry: RetryState?) {
    val c = LocalLm.current
    val context = LocalContext.current
    // 词库照定下来的界面语言挑（docs/04-多语言.md），同界面上别的字
    val lang = LanguageTable.words(LocalUiLanguage.current)
    val words = remember(lang) {
        PulseWords.parse(context.resources.openRawResource(R.raw.pulse).bufferedReader().use { it.readText() }, lang)
    }
    // 这一轮开始的时刻照 Engine 记的（切到别的会话再切回来、页面重建都不从 0 数）；没有的照第一次出现时
    val start = remember(startedAt) { startedAt ?: System.currentTimeMillis() }
    // 换词的状态、等人回答的那几段照这一轮留着（[PulseTurns]）：切回来、页面重建以后接着用，词不换、等过的照旧不算
    val turn = remember(start) { PulseTurns.shared.of(start) { System.nanoTime() } }
    val pulse = turn.pulse
    // 新来的一步、一步做完（换词看它）跟着表的拍子看（[beats]），不在 Engine 交字的那一刻多出一次重组的检查
    val liveState = live.beats()
    val beat by remember(items) { derivedStateOf { Pulse.beatOf(items) + liveBeat(liveState) } }
    val beatNow by rememberUpdatedState(beat)
    val wordsNow by rememberUpdatedState(words)
    val waiting = asking.collectAsState().value.isNotEmpty()
    // 等人的那几段不算用时：记下等了多久、从什么时候开始等（记在 [turn] 里）
    LaunchedEffect(turn, waiting) {
        val now = System.currentTimeMillis()
        if (waiting) turn.startWaiting(now) else turn.stopWaiting(now)
    }
    // 写出来的词、用时、这个词什么时候换上的（流光照它从头扫）：只在变了时写，组合跟着字变，不跟着表走。
    // 第一次组合就照现在算好（切回一个在跑的会话、页面重建时这一行重新组合）：原来初值是空的词和「0s」，等下一拍才写真的，
    // 切回来那一帧先画「0s」再跳到真的用时（帮手一百 2026-12-06）
    val firstAt = remember { System.currentTimeMillis() }
    var word by remember { mutableStateOf(pulse.wordAfter(start, firstAt - start - turn.waited, beat, firstAt, words)) }
    var clock by remember { mutableStateOf(TlTime.job(firstAt - start - turn.waited)) }
    var since by remember { mutableStateOf(pulse.shown) }
    // 重试（miyu-web `pulse/line.js` 的 `retryLine`）：还在等的倒数，到点以后写「重试 3/8：原话」
    val retryNow by rememberUpdatedState(retry)
    var retryWait by remember { mutableStateOf<String?>(null) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    // 写的时候跟着共用的表的下一拍（[AnimClock.atBeat]）：换词、用时变了和流光落在同一帧，不另出一帧
    val tick = LocalAnimClock.current
    LaunchedEffect(lifecycle, tick) {
        val owner = Any()
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                val now = System.currentTimeMillis()
                val ran = now - start - turn.waited
                val w = pulse.wordAfter(start, ran, beatNow, now, wordsNow)
                val shownAt = pulse.shown
                val t = TlTime.job(ran)
                val r = retryNow?.takeIf { it.due > now }?.let { TlTime.job(((it.due - now + 999) / 1000) * 1000) }
                if (w != word || shownAt != since || t != clock || r != retryWait) {
                    val write = {
                        if (w != word) word = w
                        if (shownAt != since) since = shownAt
                        if (t != clock) clock = t
                        if (r != retryWait) retryWait = r
                    }
                    if (tick == null) write() else tick.atBeat(owner, write)
                }
                delay(TICK_MS)
            }
        }
    }
    val tc = tlColors()
    // 换词、走表、重试的那句（核心给的报错里可能有表情、全角字）都放进同一个定死的格子（[onLine]），同一条基线、不上下动（docs/02 第四节）
    val slot = rememberLineSlot(PulseStyle)
    // 量多会话来回切换时走表跳不跳（帮手九十七）：每次组合时写的词和用时
    MotionTrace.frame { "TP w=$word c=$clock" }
    if (waiting) {
        Text(stringResource(R.string.pulse_waiting), color = tc.soft, style = PulseStyle, maxLines = 1, modifier = Modifier.onLine(slot).testTag("pulse_waiting"))
        return
    }
    val spec = remember(c) { Shimmer.pulse(c.accent) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        // 用时紧跟在这个词和三格点后面（终端 `ui/status.rs`：「用时空一格紧跟着，换了长短不一的词跟着走」；原来照 miyu-web 垫着
        // 最宽的词，短词后面空一大截，2026-12-01 项目主人在终端上否了「一直留着最大字符串的宽度」）。
        // 点 `.`、`..`、`...` 跟着流光轮（一趟三格），没画的格子占着地方：点轮换时用时不左右跳
        val length = word.length
        ShimmerText(word + ".".repeat(DOTS), spec, PulseStyle, Modifier.onLine(slot), restartKey = since, cut = { phase -> length + (phase * DOTS).toInt().coerceIn(0, DOTS - 1) + 1 })
        // 间距照 miyu-web `.pulse-clock` 的 0.4em（13sp 的字约 5dp）
        Spacer(Modifier.width(5.dp))
        Text(clock, color = spec.base, style = PulseStyle.copy(fontSize = 13.sp), maxLines = 1, modifier = Modifier.onLine(slot).testTag("pulse_clock"))
        if (retry != null) {
            val wait = retryWait
            Text(
                if (wait != null) stringResource(R.string.retry_wait, wait, retry.attempt, retry.limit, retry.message.flat())
                else stringResource(R.string.retry_now, retry.attempt, retry.limit, retry.message.flat()),
                color = tc.soft,
                style = PulseStyle.copy(fontSize = 13.sp, fontWeight = FontWeight.Normal),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false).onLine(slot).testTag("pulse_retry"),
            )
        }
    }
}

/** 换行、连着的空白压成一个空格（只有一行，放不下的截掉）。 */
private fun String.flat(): String = replace(Regex("\\s+"), " ").trim()

/** 在进行的那一段里出过几件事（新来的一步、一步做完）。 */
private fun liveBeat(live: State<Any?>): Int {
    val s = live.value as? ChatItem.Steps ?: return 0
    return s.steps.size + s.steps.count { it.endedAt != null }
}

private const val TICK_MS = 250L

/**
 * 输入框上面那一叠第一行里能点的那几格（循环那一格、「立即发送」），触摸的范围多出来的那截往上伸的份（[touchAtLeast]）：这一行 24dp、
 * 字约 20dp 居中，44dp 多出来约 24dp，往上三分之二（约 16dp：这一叠上沿留的 6dp 加列表底下留的 8dp，都是空的），往下三分之一
 * （约 8dp：到这一叠下沿，下面是输入框，不往里伸；下面还有一行时伸进它的上沿，这一行 zIndex 在上，先接到）。
 */
internal const val DOCK_TOUCH_UP = 2f / 3f
private const val DOTS = 3

/** 运行状态行：14sp、600 粗（miyu-web `.dock-pulse`）。 */
private val PulseStyle = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold)

/** 排着的话：13sp。 */
private val QueueStyle = TextStyle(fontSize = 13.sp, lineHeight = 20.sp)
