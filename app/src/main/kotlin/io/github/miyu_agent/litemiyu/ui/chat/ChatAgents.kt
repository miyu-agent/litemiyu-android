package io.github.miyu_agent.litemiyu.ui.chat

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.miyu_agent.litemiyu.ui.onLine
import io.github.miyu_agent.litemiyu.ui.rememberLineSlot
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.engine.Engine
import io.github.miyu_agent.litemiyu.engine.OpenSession
import io.github.miyu_agent.litemiyu.engine.backToMain
import io.github.miyu_agent.litemiyu.engine.canTalkToAgents
import io.github.miyu_agent.litemiyu.engine.interruptAgent
import io.github.miyu_agent.litemiyu.engine.sayToAgent
import io.github.miyu_agent.litemiyu.ui.Haptics
import io.github.miyu_agent.litemiyu.ui.markdown.BodyStyle
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalDensity
import io.github.miyu_agent.litemiyu.engine.pausePeek
import io.github.miyu_agent.litemiyu.engine.resumePeek
import io.github.miyu_agent.litemiyu.engine.stopJob
import io.github.miyu_agent.litemiyu.ui.LmIcons
import io.github.miyu_agent.litemiyu.ui.drawer.MenuDot
import io.github.miyu_agent.litemiyu.ui.settings.AskDialog
import io.github.miyu_agent.litemiyu.ui.side.SideToggle
import io.github.miyu_agent.litemiyu.ui.side.SideState
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm

/**
 * 顶栏（从 [ChatScreen] 拆出来的）：左边打开会话列表，中间会话的名字，右边打开右侧边栏。在看子代理的对话时（docs/02 第二十一节）左边换成
 * 返回（回到主会话），中间写核心给的那一句「子代理 · 名字」（终端切进去以后输入框右上角写的，miyu-web 是顶上的路径加「← 返回」）；
 * 右侧边栏照旧能开，画的是主会话的（正在看的那个子代理那一行高亮，miyu-web 仪表盘）。[running] 是主会话里在跑的后台任务几个：右边的按钮上
 * 转圈的小环照它（[SideToggle]）。
 */
@Composable
internal fun ChatTopBar(s: OpenSession, menuDot: Boolean, side: SideState?, running: Int, onOpenDrawer: () -> Unit, onBack: () -> Unit) {
    val c = LocalLm.current
    val agent = s.agent
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().height(56.dp)) {
        if (agent != null) {
            IconButton(onClick = onBack, modifier = Modifier.testTag("agent_back")) {
                Icon(LmIcons.Back, stringResource(R.string.agents_back), tint = c.text)
            }
        } else {
            IconButton(onClick = onOpenDrawer, modifier = Modifier.testTag("menu")) {
                Icon(LmIcons.Menu, stringResource(R.string.open_drawer), tint = c.text)
                if (menuDot) MenuDot()
            }
        }
        // 标题从「新会话」换成起好的标题（可能带表情）时不上下动：放进定死的格子（[onLine]，docs/02 第四节）
        val titleStyle = androidx.compose.material3.LocalTextStyle.current.merge(TitleBarStyle)
        Text(
            agent?.let { it.tag.ifEmpty { stringResource(R.string.agents_tag, it.title) } } ?: s.title ?: stringResource(R.string.untitled),
            color = c.text,
            style = titleStyle,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).onLine(rememberLineSlot(titleStyle)).testTag("title"),
        )
        SideToggle(side, enabled = s.sessionId != null, running = running)
    }
}

/**
 * 在看子代理的对话时输入框的位置（docs/02 第二十一节）。能说话的（核心 `agents` ≥ 2、列表里它 `talkable`，docs/01 第三十节）是平常的输入框
 * （终端看着子会话时输入框交给它，`core/engine/viewing.rs` 的 `for_kid`）：只发字，没有「＋」、模型、命令列表；它这一轮在跑时发的排着
 * （核心排，输入框上面「排着的话」），停止键打断它这一轮（`agents/interrupt`，不问，同主会话的停止键；要停掉它是右侧边栏任务卡片上的
 * 「停止」）。不能说话的（停了、叫不起来、以前的运行里派的、旧的核心）是只读的那一条（[AgentBar]）。系统的返回键回到主会话。
 */
@Composable
internal fun AgentInput(engine: Engine, s: OpenSession, input: TextFieldState, canSend: Boolean, focus: FocusRequester, hint: String) {
    val agent = s.agent ?: return
    val haptics = Haptics.current()
    BackHandler { engine.backToMain() }
    if (!agent.talkable) return AgentBar(engine, s)
    Composer(
        input = input,
        running = s.running,
        canSend = canSend,
        hint = hint,
        focus = focus,
        onSend = {
            haptics.press()
            // 只发字（约定：图不发），斜杠命令、`!` 开头的照原话交给它（约定：不认）
            if (engine.sayToAgent(input.text.toString().trim())) input.clearText()
        },
        onStop = {
            haptics.press()
            engine.interruptAgent()
        },
    )
}

/**
 * 不能往里说话的子代理那一页输入框的位置：一条同样圆角、同样高的框（和输入框换过来时下面不跳），写明不能说话（核心带 `agents` ≥ 2 的写核心
 * 那一句「这个子代理已经停了，不能再往里说话」，旧的核心写「子代理的对话只能查看」）和「回到主会话」；旧的核心里它这一轮在跑时右边是停止键：
 * 停这个子代理（核心 `jobs/stop`，先问一句，同右侧边栏「后台任务」卡里的停止），不是停主会话。
 */
@Composable
private fun AgentBar(engine: Engine, s: OpenSession) {
    val agent = s.agent ?: return
    val c = LocalLm.current
    var asking by remember { mutableStateOf(false) }
    // 和一行字的输入框一样高（[Composer]：框里上 14dp、一行正文、下 2dp，第二行 48dp 加下 2dp）
    val tall = 66.dp + with(LocalDensity.current) { BodyStyle.lineHeight.toDp() }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 12.dp, end = 12.dp, top = 8.dp)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh, FieldShape)
            .heightIn(min = tall)
            .padding(start = 18.dp, end = 4.dp)
            .testTag("agent_bar"),
    ) {
        // 放不下（英文、大字体）：说明最多折两行、末尾截短，「回到主会话」一行不折、不截（它是这里要做的事）
        Text(
            stringResource(if (engine.canTalkToAgents) R.string.agents_stopped else R.string.agents_read_only),
            color = c.faint,
            style = SmallStyle,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(vertical = 8.dp),
        )
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .heightIn(min = 48.dp)
                .clickable(role = Role.Button) { engine.backToMain() }
                .padding(horizontal = 10.dp)
                .testTag("agent_to_main"),
        ) {
            Text(stringResource(R.string.agents_to_main), color = c.accent, style = SmallStyle, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
        }
        if (s.running && !engine.canTalkToAgents) {
            RoundButton(
                onClick = { asking = true },
                enabled = true,
                container = c.text,
                tag = "agent_stop",
                description = stringResource(R.string.jobs_stop),
            ) { Icon(LmIcons.Stop, null, tint = MaterialTheme.colorScheme.surface, modifier = Modifier.size(14.dp)) }
        }
    }
    if (asking) {
        AskDialog(
            title = stringResource(R.string.jobs_stop_agent_title),
            text = agent.title + "\n\n" + stringResource(R.string.jobs_stop_effect),
            confirm = stringResource(R.string.jobs_stop),
            danger = true,
            dismiss = stringResource(R.string.jobs_keep),
            onConfirm = {
                asking = false
                engine.stopJob(agent.parent, agent.job)
            },
            onDismiss = { asking = false },
        )
    }
}

/** 子代理的对话里只能复制：你说的话（主会话交代的那一句、你往里说的）没有编辑，收尾行没有重做（约定没有往子代理撤回、重做）。 */
internal val ReadOnlyTurns = TurnActions(undo = false, enabled = false, editable = emptySet(), redoFooter = null, onEdit = {}, onRedo = {})

/**
 * 在看子代理时应用到了后台：告诉核心不看了（不推了，docs/01 第十五节「应用说不看了以后不再推」），回到前台再要一遍它的对话（后台时没推的
 * 接上）。不在看子代理的什么都不做。
 */
@Composable
internal fun PeekLifecycle(engine: Engine, active: Boolean) {
    if (!active) return
    val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    androidx.compose.runtime.DisposableEffect(owner, engine) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            when (event) {
                androidx.lifecycle.Lifecycle.Event.ON_STOP -> engine.pausePeek()
                androidx.lifecycle.Lifecycle.Event.ON_START -> engine.resumePeek()
                else -> Unit
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
}

/** 顶栏的标题：17sp、中等粗细（行高照主题正文的）。 */
private val TitleBarStyle = androidx.compose.ui.text.TextStyle(fontSize = 17.sp, fontWeight = FontWeight.Medium)
