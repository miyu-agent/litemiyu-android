package io.github.miyu_agent.litemiyu.ui.chat

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import io.github.miyu_agent.litemiyu.engine.Engine
import io.github.miyu_agent.litemiyu.engine.MessageQueue
import io.github.miyu_agent.litemiyu.engine.OpenSession
import io.github.miyu_agent.litemiyu.engine.sendNow
import io.github.miyu_agent.litemiyu.engine.withdraw
import io.github.miyu_agent.litemiyu.media.Attacher
import io.github.miyu_agent.litemiyu.ui.Haptics
import io.github.miyu_agent.litemiyu.ui.Motion
import kotlinx.coroutines.launch

/**
 * 输入框上面那一叠（从 [ChatScreen] 拆出来的）：提示条、运行状态行、排着的话、正在编辑的那一条（[PulseDock]）。
 * 提示条高度照一段收起的时长和曲线（docs/02 第十一节第 2 条）；问通知的那一条等一轮结束的过渡都停了才出来（App）。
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
    val motion = Motion.on()
    key(s.sessionId) {
        Column(
            Modifier
                .then(if (motion) Modifier.animateContentSize(tween(Tl.FOLD_MS, easing = Tl.Ease)) else Modifier)
                .then(if (MotionTrace.on) Modifier.onGloballyPositioned { MotionTrace.dockTop = it.positionInRoot().y } else Modifier),
        ) { banner() }
        PulseDock(
            running = s.running,
            items = s.items,
            live = engine.live,
            asking = engine.pending,
            queue = queue,
            onWithdraw = { q ->
                haptics.press()
                // 撤回的字放回输入框：框里已经有字的，撤回的放在前面（它是先打的）。附件放回附件区。
                scope.launch {
                    val back = engine.withdraw(q.id) ?: return@launch
                    val text = back.text
                    val now = input.text.toString()
                    if (text.isNotEmpty()) input.setTextAndPlaceCursorAtEnd(if (now.isBlank()) text else "$text\n$now")
                    attacher?.restore(back.attachments)
                    typeAgain()
                }
            },
            startedAt = s.turnStartedAt,
            retry = s.retry,
            editing = s.editing != null,
            onCancelEdit = {
                haptics.press()
                editor.cancel()
            },
            onSendNow = {
                haptics.press()
                engine.sendNow()
                onSendNow()
            },
        )
    }
}
