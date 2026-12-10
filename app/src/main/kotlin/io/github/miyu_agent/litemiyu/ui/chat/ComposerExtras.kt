package io.github.miyu_agent.litemiyu.ui.chat

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.engine.MenuCommand
import io.github.miyu_agent.litemiyu.engine.CommandMenu
import io.github.miyu_agent.litemiyu.engine.Tip
import io.github.miyu_agent.litemiyu.engine.TipPicker

/**
 * 输入框空着时写的那条小提示（docs/02 第八节第 6 条）：[tips] 是这时候能显示的几条（[io.github.miyu_agent.litemiyu.engine.Tips.available]）。
 * 只在输入框空不空变了、候选变了时重算，打字时不跟着重组。候选是空的时是空串（输入框照旧写默认的那句）。
 */
@Composable
fun rememberTip(input: TextFieldState, tips: List<Tip>): String {
    val picker = remember { TipPicker(System.nanoTime()) }
    val empty by remember(input) { derivedStateOf { input.text.isEmpty() } }
    val tip = remember(empty, tips) { picker.see(empty, tips) } ?: return ""
    return stringResource(tipText(tip))
}

private fun tipText(t: Tip): Int = when (t) {
    Tip.QUEUE -> R.string.tip_queue
    Tip.ATTACH -> R.string.tip_attach
    Tip.MODEL -> R.string.tip_model
    Tip.TIMELINE -> R.string.tip_timeline
    Tip.COPY -> R.string.tip_copy
    Tip.DRAWER -> R.string.tip_drawer
    Tip.USAGE -> R.string.tip_usage
    Tip.COMMANDS -> R.string.tip_commands
    Tip.UNDO -> R.string.tip_undo
}

/**
 * 命令列表浮在输入框上面（[CommandList]）：输入框里的字以「/」开头时出来。读输入框的字只在这一小块里，打字时不带着对话页重组。
 */
@Composable
fun CommandOverlay(input: TextFieldState, commands: List<MenuCommand>, onPick: (MenuCommand) -> Unit, modifier: Modifier = Modifier, room: Dp = Dp.Infinity) {
    val shown by remember(input, commands) { derivedStateOf { CommandMenu.match(input.text.toString(), commands) } }
    // 打的字（「/」后面的）：列表里对上的字上色
    val typed by remember(input) { derivedStateOf { input.text.toString().removePrefix("/") } }
    // 收起的那一下还画着最后一次的几条（往下沉、淡出）
    var last by remember { mutableStateOf<List<MenuCommand>>(emptyList()) }
    shown?.let { SideEffect { last = it } }
    val ms = if (reducedMotion()) 0 else 160
    AnimatedVisibility(
        shown != null,
        enter = fadeIn(tween(ms)) + slideInVertically(tween(ms, easing = Tl.Ease)) { it / 12 },
        exit = fadeOut(tween(ms)) + slideOutVertically(tween(ms)) { it / 12 },
        modifier = modifier,
    ) {
        CommandList(shown ?: last, onPick, room = room, query = typed)
    }
}
