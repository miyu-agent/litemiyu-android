package io.github.miyu_agent.litemiyu.ui.chat

import io.github.miyu_agent.litemiyu.ui.Haptics
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.engine.CoreStatus
import io.github.miyu_agent.litemiyu.engine.Engine
import io.github.miyu_agent.litemiyu.engine.SessionStatus
import io.github.miyu_agent.litemiyu.engine.sendNow
import io.github.miyu_agent.litemiyu.engine.withdraw
import io.github.miyu_agent.litemiyu.ui.LmIcons
import io.github.miyu_agent.litemiyu.ui.Motion
import io.github.miyu_agent.litemiyu.ui.sheets.ModelSheet
import io.github.miyu_agent.litemiyu.ui.sheets.SessionSheet
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm
import kotlinx.coroutines.launch

/**
 * 对话页（docs/02 第三节的 1）：顶栏、核心退出的提示、消息列表、输入框、状态行；换模型和「这个会话」两个底部面板。
 * 内容限宽 720dp 居中（横屏、平板）。
 */
@Composable
fun ChatScreen(
    engine: Engine,
    onOpenDrawer: () -> Unit,
    onOpenSettings: () -> Unit,
    noFileAccess: Boolean,
    onPickDir: () -> Unit,
    onGrantFiles: () -> Unit,
    banner: @Composable () -> Unit = {},
    onBackgroundHelp: () -> Unit = {},
) {
    val s by engine.open.collectAsState()
    val queue by engine.queue.collectAsState()
    val core by engine.core.collectAsState()
    val c = LocalLm.current
    var sheet by rememberSaveable { mutableIntStateOf(SHEET_NONE) }
    val input = rememberTextFieldState()
    val listState = rememberLazyListState()
    // 展开了哪几段、哪几步：键在会话里不重，换了会话就清掉。
    val open = remember(s.sessionId) { mutableStateMapOf<String, Boolean>() }
    val scope = rememberCoroutineScope()
    val haptics = Haptics.current()
    val canSend = core is CoreStatus.Ready && s.status == SessionStatus.Open && !s.replaying

    Box(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.safeDrawing),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            Modifier
                .widthIn(max = 720.dp)
                .fillMaxSize(),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().height(56.dp)) {
                IconButton(onClick = onOpenDrawer, modifier = Modifier.testTag("menu")) {
                    Icon(LmIcons.Menu, stringResource(R.string.open_drawer), tint = c.text)
                }
                Text(
                    s.title ?: stringResource(R.string.untitled),
                    color = c.text,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                IconButton(
                    onClick = { sheet = SHEET_SESSION },
                    enabled = s.sessionId != null,
                    modifier = Modifier.testTag("more"),
                ) {
                    Icon(LmIcons.More, stringResource(R.string.this_session), tint = c.text)
                }
            }
            CoreBanner(core, onRestart = engine::restart, onHelp = onBackgroundHelp)
            Box(Modifier.weight(1f)) {
                val status = s.status
                when {
                    status is SessionStatus.NoModel -> NoModel(status.detail, onOpenSettings)
                    status is SessionStatus.Failed -> CenterNote(stringResource(R.string.open_failed, status.message))
                    // 载入会话：历史放完以前只显示「正在载入」（Engine 放完一次交出去）。
                    s.replaying && core is CoreStatus.Ready -> CenterNote(stringResource(R.string.replaying), working = true)
                    s.items.isNotEmpty() -> MessageList(s.items, engine.live, s.cwd, s.running, listState, open)
                    core is CoreStatus.Starting -> CenterNote(stringResource(R.string.core_starting))
                    status == SessionStatus.Opening -> CenterNote(stringResource(R.string.opening_session))
                    else -> EmptySession(s.cwd, noFileAccess, onPickDir = onPickDir, onGrantFiles = onGrantFiles)
                }
            }
            s.error?.let { err ->
                Text(
                    err,
                    color = c.error,
                    style = SmallStyle,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClickLabel = stringResource(R.string.dismiss)) { engine.dismissError() }
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
            // 提示条、排队的消息：出现、收起时高度顺着变，不跳（[Motion.SHORT] 毫秒）。
            val motion = Motion.on()
            Column(if (motion) Modifier.animateContentSize(tween(Motion.SHORT)) else Modifier) {
                banner()
                QueueBar(
                    queue,
                    running = s.running,
                    onWithdraw = { q ->
                        haptics.press()
                        // 撤回的字放回输入框：框里已经有字的，撤回的放在前面（它是先打的）。
                        scope.launch {
                            val text = engine.withdraw(q.id) ?: return@launch
                            val now = input.text.toString()
                            input.setTextAndPlaceCursorAtEnd(if (now.isBlank()) text else "$text\n$now")
                        }
                    },
                    onSendNow = {
                        haptics.press()
                        engine.sendNow()
                    },
                )
            }
            Composer(
                input = input,
                running = s.running,
                canSend = canSend,
                onSend = {
                    haptics.press()
                    if (engine.send(input.text.toString().trim())) input.clearText()
                },
                onStop = {
                    haptics.press()
                    engine.cancel()
                },
            )
            // 只在这几样变了时重算（流式时会话的状态一直在变，状态行不跟着重组）。
            val facts = remember(s.options, s.usage, s.sessionUsage, s.compacting, s.replaying, s.sessionId) { StatusFacts.of(s) }
            StatusLine(facts, onModel = { sheet = SHEET_MODEL }, onUsage = { sheet = SHEET_SESSION })
        }
    }

    when (sheet) {
        SHEET_MODEL -> ModelSheet(s, onPick = { k, v -> haptics.tick(); engine.setOption(k, v) }, onDismiss = { sheet = SHEET_NONE })
        SHEET_SESSION -> SessionSheet(
            s,
            onJump = { key ->
                sheet = SHEET_NONE
                val at = s.items.indexOfFirst { it.key == key }
                if (at >= 0) scope.launch { jumpTo(listState, s.items.size - 1 - at) }
            },
            onDismiss = { sheet = SHEET_NONE },
        )
    }
}

/** 倒着排的列表里跳到第 [index] 行，让它停在看得见的区域的最上面。 */
private suspend fun jumpTo(state: LazyListState, index: Int) {
    state.scrollToItem(index)
    val info = state.layoutInfo
    val item = info.visibleItemsInfo.firstOrNull { it.index == index } ?: return
    val room = info.viewportEndOffset - info.viewportStartOffset - item.size
    if (room > 0) state.scrollBy(-room.toFloat())
}

private const val SHEET_NONE = 0
private const val SHEET_MODEL = 1
private const val SHEET_SESSION = 2
