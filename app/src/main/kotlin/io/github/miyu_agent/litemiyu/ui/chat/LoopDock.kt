package io.github.miyu_agent.litemiyu.ui.chat

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.miyu_agent.litemiyu.LiteMiyuApp
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.acp.LoopState
import io.github.miyu_agent.litemiyu.engine.JobsView
import io.github.miyu_agent.litemiyu.engine.LoopView
import io.github.miyu_agent.litemiyu.platform.NotifyAccess
import io.github.miyu_agent.litemiyu.ui.LmIcons
import io.github.miyu_agent.litemiyu.ui.markdown.BodyStyle
import io.github.miyu_agent.litemiyu.ui.settings.DialogTags
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm
import kotlinx.coroutines.delay

/**
 * 输入框上面那一行右边的循环（docs/02 第二十三节）：照终端 `ui/loop_tag.rs`（「◷ 13:07」，右对齐、暗色）和 miyu-web
 * `packages/schedules/loop-tag.js`（同一行靠右的一格，点了开详情）。AI 还没定下一次的只画记号；搁着等撤回处理的写「循环在等撤回处理」。
 * 放不下整截时只画记号（终端 `fit`）。字只在时刻变了、过了零点时重组（不走表）。
 */
@Composable
internal fun LoopPill(loop: LoopState, onClick: () -> Unit) {
    val tc = tlColors()
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    // 「今天的只写时分」在零点换：只在那一刻重算一次（不每秒、不每分钟醒）
    LaunchedEffect(Unit) {
        while (true) {
            delay(LoopView.untilMidnight(now))
            now = System.currentTimeMillis()
        }
    }
    val tag = LoopView.tag(loop, now)
    val text = when (tag) {
        is LoopView.Tag.At -> tag.text
        LoopView.Tag.Held -> stringResource(R.string.loop_held)
        LoopView.Tag.Mark -> ""
    }
    val name = stringResource(if (loop.once) R.string.once_tag else R.string.loop_tag)
    val label = if (text.isEmpty()) name else stringResource(R.string.loop_tag_next, name, text)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        // 最多占 [PILL_MAX]：运行状态行（左边的流光、用时、重试的原话）先拿地方，放不下的这一格只画记号
        modifier = Modifier
            .widthIn(max = PILL_MAX)
            // 触摸的范围不小于 44dp、这一行看着的高不变（[touchAtLeast]，往上伸进这一叠上沿的空和列表底下的空，[DOCK_TOUCH_UP]）
            .touchAtLeast(up = DOCK_TOUCH_UP)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label }
            .touchContent(DOCK_TOUCH_UP)
            .padding(start = 8.dp, end = 2.dp)
            .testTag("loop_tag"),
    ) {
        Icon(LmIcons.Clock, null, tint = tc.soft, modifier = Modifier.size(14.dp))
        if (text.isNotEmpty()) {
            // 放不下整截（运行状态行很长、英文、大字体）：字不画，只留记号（终端 `loop_tag::fit`）
            Text(
                text,
                color = tc.soft,
                style = LoopStyle,
                maxLines = 1,
                modifier = Modifier.padding(start = 4.dp).layout { m, c ->
                    val p = m.measure(c.copy(maxWidth = Int.MAX_VALUE))
                    if (p.width > c.maxWidth) layout(0, 0) {} else layout(p.width, p.height) { p.place(0, 0) }
                },
            )
        }
    }
}

/**
 * 点那一格开的详情（miyu-web `detail.js`：那句话、什么时候、下次，底下的操作；没有暂停，终端只有停）：底部面板，和后台面板一家。
 * 下次那一项每秒走一次（面板开着时才走）。「停止循环」不问（同终端 `/loop off`），核心能当场停的当场停；旧的核心一轮在跑时照排着的话
 * 等这一轮结束再办（核心的会话线程这时在跑这一轮），按钮下面写一句（[afterTurn]）。[background] 是应用在后台时会怎样的那一句（docs/02 第二十三节，照模拟器上实测的写）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LoopSheet(loop: LoopState, afterTurn: Boolean, onStop: () -> Unit, onHelp: () -> Unit, onDismiss: () -> Unit) {
    val c = LocalLm.current
    val tc = tlColors()
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val ticking = loop.next != null && !loop.held
    LaunchedEffect(ticking, loop.next) {
        while (ticking) {
            now = System.currentTimeMillis()
            delay(1000 - now % 1000)
        }
        now = System.currentTimeMillis()
    }
    ModalBottomSheet(onDismissRequest = onDismiss, modifier = DialogTags.testTag("loop_sheet"), sheetState = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded))) {
        Column(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(LmIcons.Clock, null, tint = c.accent, modifier = Modifier.size(16.dp))
                Text(stringResource(if (loop.once) R.string.once_tag else R.string.loop_tag), color = c.accent, fontWeight = FontWeight.Bold, style = BodyStyle)
            }
            // 那句话（全文）；光打 /loop 开的写「由 AI 自己决定」（终端 woke_auto）
            val said = LoopView.prompt(loop)
            Text(
                said ?: stringResource(R.string.loop_auto),
                color = if (said == null) tc.soft else c.text,
                style = BodyStyle,
                modifier = Modifier.padding(top = 10.dp, bottom = 6.dp).testTag("loop_prompt"),
            )
            LoopRow(stringResource(R.string.loop_when), paceText(loop))
            LoopRow(stringResource(R.string.loop_next), nextText(loop, now), Modifier.testTag("loop_next"))
            if (loop.count > 0) LoopRow(stringResource(R.string.loop_count), pluralStringResource(R.plurals.loop_times, loop.count, loop.count))
            // 手机睡着、系统清掉应用时会怎样（照实说：核心的定时器不算睡眠的时间，错过的点醒来只补一次；应用被清掉循环就停了），
            // 「怎么设置」去「保持后台运行」那一页（同被系统暂停的提示）
            // 没有允许发通知（Android 13 起）：通知栏里没有那一条，照实说，并给一个去开的入口：先弹系统的权限对话框（同问通知的提示条
            // [NotifyBanner]），系统不再弹（拒绝过两次）时开系统的通知设置（同「保持后台运行」页的「通知设置」）。权限的状态和
            // 提示条、那一页同一个来源（[NotifyAccess]，回到前台时重查）
            val platform = (LocalContext.current.applicationContext as LiteMiyuApp).platform
            val notify by platform.notify.state.collectAsState()
            val context = LocalContext.current
            val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
                platform.notify.markAsked()
                if (!ok) platform.battery.openNotificationSettings(context, platform.files)
            }
            val background = when {
                notify.granted -> if (loop.once) R.string.once_background else R.string.loop_background
                else -> if (loop.once) R.string.once_background_silent else R.string.loop_background_silent
            }
            Text(stringResource(background), color = c.dim, style = SmallStyle, modifier = Modifier.padding(top = 8.dp).testTag("loop_background"))
            if (!notify.granted) {
                Text(
                    stringResource(R.string.loop_notify_allow),
                    color = c.accent,
                    style = SmallStyle,
                    modifier = Modifier.clickable(role = Role.Button) { ask.launch(NotifyAccess.PERMISSION) }.padding(vertical = 8.dp).testTag("loop_notify"),
                )
            }
            Text(
                stringResource(R.string.freeze_help),
                color = c.accent,
                style = SmallStyle,
                modifier = Modifier.clickable(role = Role.Button, onClick = onHelp).padding(vertical = 8.dp).testTag("loop_help"),
            )
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp)
                    .heightIn(min = 48.dp)
                    .clickable(role = Role.Button, onClick = onStop)
                    .testTag("loop_stop"),
                contentAlignment = Alignment.Center,
            ) {
                Text(stringResource(if (loop.once) R.string.once_stop else R.string.loop_stop), color = c.error, style = BodyStyle, fontWeight = FontWeight.Medium)
            }
            if (afterTurn) {
                Text(
                    stringResource(R.string.loop_stop_after_turn),
                    color = c.faint,
                    style = SmallStyle,
                    modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
            }
        }
    }
}

/** 名目在左、值在右的一行（miyu-web `.sch-detail-row`）。 */
@Composable
private fun LoopRow(name: String, value: String, modifier: Modifier = Modifier) {
    val c = LocalLm.current
    Row(modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.Top) {
        Text(name, color = c.dim, style = SmallStyle, modifier = Modifier.widthIn(min = 72.dp).padding(end = 12.dp))
        Text(value, color = c.text, style = SmallStyle, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun paceText(loop: LoopState): String = when (val p = LoopView.pace(loop)) {
    LoopView.Pace.Once -> stringResource(R.string.loop_once)
    LoopView.Pace.ByAi -> stringResource(R.string.loop_by_ai)
    is LoopView.Pace.Every -> stringResource(
        when (p.unit) {
            LoopView.Unit.SECONDS -> R.string.loop_every_seconds
            LoopView.Unit.MINUTES -> R.string.loop_every_minutes
            LoopView.Unit.HOURS -> R.string.loop_every_hours
            LoopView.Unit.DAYS -> R.string.loop_every_days
        },
        p.amount.toInt(),
    )
}

@Composable
private fun nextText(loop: LoopState, now: Long): String {
    if (loop.held) return stringResource(R.string.loop_held)
    val next = loop.next ?: return stringResource(R.string.loop_next_none)
    val left = LoopView.left(loop, now) ?: 0L
    return stringResource(R.string.loop_next_in, JobsView.clock(left), LoopView.at(next, now))
}

/** 输入框上面那一格最宽多少（「12-06 13:07」「循环在等撤回处理」在字体 1.3 下放得下；英文的 held 放不下时只画记号）。 */
private val PILL_MAX = 150.dp

/** 那一格的字：13sp，同排着的话。 */
private val LoopStyle = TextStyle(fontSize = 13.sp, lineHeight = 20.sp)
