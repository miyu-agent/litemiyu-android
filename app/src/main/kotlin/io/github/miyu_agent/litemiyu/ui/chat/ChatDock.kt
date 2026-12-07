package io.github.miyu_agent.litemiyu.ui.chat

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import io.github.miyu_agent.litemiyu.engine.AgentRows
import io.github.miyu_agent.litemiyu.engine.Engine
import io.github.miyu_agent.litemiyu.engine.backToMain
import io.github.miyu_agent.litemiyu.engine.interruptAgent
import androidx.compose.ui.res.stringResource
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.engine.viewAgent
import io.github.miyu_agent.litemiyu.engine.MessageQueue
import io.github.miyu_agent.litemiyu.engine.OpenSession
import io.github.miyu_agent.litemiyu.engine.sendNow
import io.github.miyu_agent.litemiyu.engine.loopStopsNow
import io.github.miyu_agent.litemiyu.engine.stopLoop
import io.github.miyu_agent.litemiyu.media.Attacher
import io.github.miyu_agent.litemiyu.ui.Haptics
import io.github.miyu_agent.litemiyu.ui.side.LocalSide
import io.github.miyu_agent.litemiyu.ui.side.SideCard
import kotlinx.coroutines.launch

/**
 * 输入框上面那一叠（从 [ChatScreen] 拆出来的）：提示条、运行状态行、排着的话、正在编辑的那一条（[PulseDock]）。
 * 这一叠里每一样出来、收回去都是同一个过渡（[Unfold]，docs/02 第十一节第 20 条）；问通知的那一条等一轮结束的过渡都停了才出来（[DockBanners]）。
 * 换了会话：提示条、运行状态行照那个会话现在的样子直接到位，不放出现、收起的过渡（docs/02 第十一节第 10 条）。
 */
@Composable
fun ChatDock(
    engine: Engine,
    s: OpenSession,
    queue: MessageQueue,
    input: TextFieldState,
    attacher: Attacher?,
    editor: Editor,
    banner: @Composable () -> Unit,
    typeAgain: () -> Unit,
    onSendNow: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val haptics = Haptics.current()
    val side = LocalSide.current
    // 子代理的状态行（docs/02 第二十一节）：主会话的列表（在看子代理时也是派它的那个会话的），只在列着的那几行变了时重组这一叠
    val viewing = s.agent?.job
    val jobs = engine.jobs.collectAsState()
    val agents by remember(viewing) { derivedStateOf { AgentRows.listed(jobs.value, viewing) } }
    var loopOpen by remember(s.sessionId) { mutableStateOf(false) }
    val loop = s.loop
    if (loopOpen && loop != null && s.agent == null) {
        LoopSheet(
            loop,
            // 「这一轮结束以后停止」：只有旧的核心（停循环要等这一轮结束）才写
            s.running && !engine.loopStopsNow,
            onStop = { haptics.press(); loopOpen = false; s.sessionId?.let { engine.stopLoop(it) } },
            onDismiss = { loopOpen = false },
        )
    }
    // 循环没了（停了、AI 不再定下一次、核心退出）：详情跟着收
    LaunchedEffect(loop == null) { if (loop == null) loopOpen = false }
    key(s.sessionId) {
        // 提示条每一条自己出来、收回去（[DockBanners]），这一层只排它们
        Column(if (MotionTrace.on) Modifier.onGloballyPositioned {
            MotionTrace.dockTop = it.positionInRoot().y
            MotionTrace.bannerHeight = it.size.height
        } else Modifier) { banner() }
        PulseDock(
            running = s.running,
            items = s.items,
            live = engine.live,
            asking = engine.pending,
            // 在看子代理时排着的话还是主会话的，不在这一页列（回到主会话照旧在）；这一页列的是往它说的、核心排着还没带上的几句
            // （EngineAgentTalk.kt），不能撤回（约定没有），「立即发送」是打断它这一轮（核心接着开一轮说排着的，同终端两下 Esc）
            queue = s.agent?.let { MessageQueue(it.queued) } ?: queue,
            withdrawable = s.agent == null,
            // 在和谁说话（终端写在输入框上边框的右边：暗色「子代理 · 名字」）：只在能往里说话时写，放在循环那一格的位置
            talkTo = s.agent?.takeIf { it.talkable }?.let { it.tag.ifEmpty { stringResource(R.string.agents_tag, it.title) } },
            agents = agents,
            viewingAgent = viewing,
            onPickAgent = { job ->
                haptics.press()
                if (job == null) engine.backToMain() else engine.viewAgent(job)
            },
            // 「还有 N 个」：开右侧边栏、滚到「后台任务」卡（同输入框下面那一行里后台任务的入口，项目主人 2026-12-06）
            onMoreAgents = {
                haptics.press()
                side?.open(SideCard.TASKS)
            },
            onWithdraw = { q ->
                haptics.press()
                // 撤回的字放回输入框、附件放回附件区（打 `/undo` 时有排着的也走它，ChatCommands.kt）
                scope.launch { withdrawToInput(engine, q.id, input, attacher, typeAgain) }
            },
            // 看着子代理时不写（同终端、miyu-web：循环是主会话的）
            loop = s.loop.takeIf { s.agent == null },
            onLoop = { haptics.press(); loopOpen = true },
            startedAt = s.turnStartedAt,
            retry = s.retry,
            editing = s.editing != null,
            onCancelEdit = {
                haptics.press()
                editor.cancel()
            },
            onSendNow = {
                haptics.press()
                if (s.agent != null) engine.interruptAgent() else engine.sendNow()
                onSendNow()
            },
        )
    }
}
