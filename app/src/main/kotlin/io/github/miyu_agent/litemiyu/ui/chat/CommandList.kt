package io.github.miyu_agent.litemiyu.ui.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.engine.MenuCommand
import io.github.miyu_agent.litemiyu.ui.markdown.MonoStyle
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm

/**
 * 命令列表（docs/02 第八节第 7 条，照 miyu-web `styles/dock.css` 的 `.dock-commands` 手机上的样子）：头一行「命令 · N 条」，
 * 一条两行：`/名字 参数的提示`（等宽，参数暗）、下面说明（小一号、暗、折行写全），一行至少 44dp 好点；最多露六条、最高半屏，
 * 多的在里面滚。半透明的面板、一圈细线、浮起来的阴影。点一条交给 [onPick]（填进输入框，焦点留在输入框里）。
 * [room] 是它上面还有多高（对话区这一格的高：键盘开着、横屏时矮）：整块不高过它，放不下的在里面滚，不盖到顶栏上去。
 */
@Composable
fun CommandList(commands: List<MenuCommand>, onPick: (MenuCommand) -> Unit, modifier: Modifier = Modifier, room: Dp = Dp.Infinity) {
    val c = LocalLm.current
    val tc = tlColors()
    val shape = RoundedCornerShape(14.dp)
    // 头一行和面板的内边距占的高（[CHROME]）让出来，剩下的给列表。连两条都放不下时（横屏、键盘开着：对话区只剩一两行字的高）
    // 头一行「命令 · N 条」不要了、内边距收小，让出来的都给列表（打字照样筛）
    val tight = room < CHROME + 104.dp
    val fit = if (tight) (room - 10.dp).coerceAtLeast(44.dp) else room - CHROME
    val maxH = minOf(minOf(ROWS * 52, (LocalConfiguration.current.screenHeightDp * 0.46f).toInt()).dp, fit)
    Column(
        modifier
            .fillMaxWidth()
            .shadow(8.dp, shape)
            .background(MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.97f), shape)
            .border(1.dp, c.faint.copy(alpha = 0.35f), shape)
            .padding(if (tight) 2.dp else 6.dp)
            .testTag("commands"),
    ) {
        if (!tight) {
            Text(
                stringResource(R.string.commands_header, commands.size),
                color = c.faint,
                style = HeadStyle,
                modifier = Modifier.padding(start = 10.dp, end = 10.dp, top = 4.dp, bottom = 6.dp),
            )
        }
        Column(Modifier.heightIn(max = maxH).verticalScroll(rememberScrollState())) {
            for (cmd in commands) {
                val name = buildAnnotatedString {
                    append("/" + cmd.name)
                    cmd.inputHint?.let { withStyle(SpanStyle(color = c.faint)) { append(" $it") } }
                }
                Column(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 44.dp)
                        .clickable(role = Role.Button) { onPick(cmd) }
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                        .testTag("command_${cmd.name}"),
                ) {
                    Text(name, color = c.text, style = MonoStyle)
                    if (cmd.description.isNotBlank()) {
                        Text(cmd.description, color = tc.soft, style = SummaryStyle, modifier = Modifier.padding(top = 1.dp))
                    }
                }
            }
        }
    }
}

private const val ROWS = 6

/** 面板的内边距、头一行「命令 · N 条」、浮着离输入框的那一点（ChatScreen 的 bottom 6dp）加起来的高。 */
private val CHROME = 48.dp

/** 头一行：12sp、暗（miyu-web `.commands-head`）。 */
private val HeadStyle = TextStyle(fontSize = 12.sp, lineHeight = 16.sp)

/** 说明：12sp，行高 1.45（miyu-web 窄屏的 `.command-summary`）。 */
private val SummaryStyle = TextStyle(fontSize = 12.sp, lineHeight = 17.sp)
