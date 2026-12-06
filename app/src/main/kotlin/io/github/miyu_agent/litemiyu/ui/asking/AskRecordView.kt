package io.github.miyu_agent.litemiyu.ui.asking

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.engine.AskRecord
import io.github.miyu_agent.litemiyu.engine.ChatItem
import io.github.miyu_agent.litemiyu.ui.chat.MarkDot
import io.github.miyu_agent.litemiyu.ui.chat.Tl
import io.github.miyu_agent.litemiyu.ui.chat.TlIcons
import io.github.miyu_agent.litemiyu.ui.chat.tlColors
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm

/**
 * 答完以后正文里的记录（原来照 miyu-web `packages/asking/report.js`）：当成时间线的一步、不要卡片（2026-10-24 项目主人），和时间线同一套字和
 * 图标那一列。每一问先写问题的原文（暗色，照宽度折行，不截断），下面一行「→ 回答」（正文色、中等粗细）；短名 `header` 不画
 * （2026-12-07 项目主人：「提问，选择了回答之后显示的不是问题和回答」，终端同一天 DR-2）。「→ 」单独一格，回答在右边一格里：自己写的
 * 几行照原样分行，折下来的行和「→」后面的字对齐。没答的「→ 未回答」红色，有补充的在回答下面暗色一行。几问之间空 [GAP]；第一问前面
 * 一个 `message-circle`。没答成的（取消、打断）暗色一行「● 提问已取消」。
 */
@Composable
fun AskRecordView(item: ChatItem.Asked) {
    val tc = tlColors()
    val c = LocalLm.current
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .testTag("asked_${item.key}"),
    ) {
        when (val r = item.record) {
            is AskRecord.Answered -> {
                val missing = stringResource(R.string.ask_unanswered)
                r.rows.forEachIndexed { i, row ->
                    Row(verticalAlignment = Alignment.Top, modifier = Modifier.padding(top = if (i == 0) 1.dp else GAP, bottom = 1.dp)) {
                        Box(Modifier.width(Tl.Col).height(19.dp), contentAlignment = Alignment.Center) {
                            if (i == 0) Icon(TlIcons.Sessions, null, tint = tc.soft, modifier = Modifier.size(Tl.Icon))
                        }
                        Spacer(Modifier.width(Tl.Gap + 4.dp))
                        Column(Modifier.weight(1f)) {
                            Text(row.question, style = Tl.Soft, color = tc.soft, modifier = Modifier.testTag("asked_q_$i"))
                            Row {
                                val said = row.answer
                                val answer = if (said != null) Tl.Soft.copy(fontWeight = FontWeight.Medium) else Tl.Soft
                                val color = if (said != null) tc.text else c.error
                                Text(ARROW, style = answer, color = color)
                                Column(Modifier.weight(1f)) {
                                    Text(said ?: missing, style = answer, color = color, modifier = Modifier.testTag("asked_a_$i"))
                                    row.note?.let {
                                        Text(stringResource(R.string.ask_notes_line, it), style = Tl.Soft.copy(fontSize = 12.sp, lineHeight = 17.sp), color = tc.soft)
                                    }
                                }
                            }
                        }
                    }
                }
            }
            AskRecord.Cancelled -> Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.width(Tl.Col), contentAlignment = Alignment.Center) {
                    // 自己画（[MarkDot]），不用字的「●」：中文的字体里是全角的，字体 1.3 时变大
                    MarkDot(c.faint, size = 6.dp)
                }
                Spacer(Modifier.width(Tl.Gap + 4.dp))
                Text(stringResource(R.string.ask_cancelled_question), style = Tl.Soft, color = c.faint)
            }
        }
    }
}

/** 回答前面那一格（终端 DR-2 的 `answered_line`「→ {answer}」）。 */
private const val ARROW = "→ "

/** 几问之间的空。 */
private val GAP = 6.dp
