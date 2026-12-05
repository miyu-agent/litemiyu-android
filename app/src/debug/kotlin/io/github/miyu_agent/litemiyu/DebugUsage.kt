package io.github.miyu_agent.litemiyu

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.miyu_agent.litemiyu.acp.ConfigOption
import io.github.miyu_agent.litemiyu.acp.ContextState
import io.github.miyu_agent.litemiyu.acp.ContextUsage
import io.github.miyu_agent.litemiyu.acp.Cost
import io.github.miyu_agent.litemiyu.acp.SelectOption
import io.github.miyu_agent.litemiyu.acp.SessionUsage
import io.github.miyu_agent.litemiyu.acp.TurnUsage
import io.github.miyu_agent.litemiyu.engine.ChatItem
import io.github.miyu_agent.litemiyu.engine.OpenSession
import io.github.miyu_agent.litemiyu.engine.SessionStatus
import io.github.miyu_agent.litemiyu.engine.TurnOutcome
import io.github.miyu_agent.litemiyu.engine.Usage
import io.github.miyu_agent.litemiyu.ui.chat.SmallStyle
import io.github.miyu_agent.litemiyu.ui.chat.UsageFacts
import io.github.miyu_agent.litemiyu.ui.chat.UsageLine
import io.github.miyu_agent.litemiyu.ui.chat.TurnFooter
import io.github.miyu_agent.litemiyu.ui.side.SideActions
import io.github.miyu_agent.litemiyu.ui.side.ContextPart
import io.github.miyu_agent.litemiyu.ui.side.SessionPart
import io.github.miyu_agent.litemiyu.ui.side.UsagePart
import io.github.miyu_agent.litemiyu.ui.side.WorkspacePart
import io.github.miyu_agent.litemiyu.ui.side.SideFacts
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm
import org.json.JSONObject

/**
 * 用量明细的几种样子（只在 debug 包里）：数据照 docs/01「用量明细」的例子造。核心带上这个扩展以前，带扩展的那条路在这里看。
 * [sheet] 为真时摆状态面板里的几段（`StatusSheet` 的会话、工作区、上下文、用量，不带面板）。
 */
@Composable
fun DebugUsage(sheet: Boolean) {
    val c = LocalLm.current
    val model = ConfigOption.Select(
        ConfigOption.MODEL, "Model", null, null, "deepseek/deepseek-v4.1-flash",
        listOf(SelectOption("deepseek/deepseek-v4.1-flash", "deepseek-v4.1-flash", "DeepSeek", null)),
        JSONObject(),
    )
    val base = OpenSession(status = SessionStatus.Open, sessionId = "debug-usage", title = "用量明细", cwd = "/storage/emulated/0/LiteMiyu",
        options = listOf(model), usage = Usage(5100, 1_000_000, null))
    fun ext(used: Long, state: ContextState? = null) = base.copy(
        usage = Usage(used, 1_000_000, null),
        sessionUsage = SessionUsage(listOf("Σ29.7k(C80%)", "$0.00212"), ContextUsage(used, 1_000_000, 85, state),
            29_700, 27_100, 1_500, 21_700, 0, "$0.00212"),
    )
    if (sheet) {
        val none: (String) -> Unit = {}
        val on = SideActions(null, none, none, {}, {}, none)
        val f = SideFacts.of(ext(51_000))
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 20.dp)) {
            SessionPart(f, on)
            WorkspacePart(f, canChangeDir = false, noFileAccess = false, on = on)
            ContextPart(f)
            UsagePart(f)
        }
        return
    }
    val turn = TurnUsage(listOf("19:46", "deepseek/deepseek-v4.1-flash", "16.9s", "13.9k(C68%)", "101 tok/s"),
        "2026-12-03T19:46:02+08:00", "deepseek/deepseek-v4.1-flash", 16.9, 13_900, 1_700, 9_450, 0, 101.0)
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(top = 8.dp)) {
        Label("一轮下面那一行：带扩展、旧核心、中断")
        TurnFooter(ChatItem.Footer("f1", 0, turn.model, 16_900, TurnOutcome.Done, turn, "回答的原文"))
        TurnFooter(ChatItem.Footer("f2", System.currentTimeMillis(), "deepseek/deepseek-v4.1-flash", 9_400, TurnOutcome.Done, null, "回答"))
        TurnFooter(ChatItem.Footer("f3", 0, null, null, TurnOutcome.Cancelled, turn.copy(parts = listOf("19:47", "deepseek/deepseek-v4.1-flash", "3.1s")), ""))
        HorizontalDivider(color = c.faint)
        Label("输入框下面那一行用量：旧核心（只有上下文和花费）")
        UsageLine(UsageFacts.of(base.copy(usage = Usage(5100, 128_000, Cost(0.0123, "CNY")))), {})
        Label("带扩展：平常、接近压缩线（警告色）")
        UsageLine(UsageFacts.of(ext(5100)), {})
        UsageLine(UsageFacts.of(ext(790_000)), {})
        Label("带扩展：正在压缩、超过窗口、压缩失败（错误色）")
        UsageLine(UsageFacts.of(ext(850_000, ContextState.COMPACTING)), {})
        UsageLine(UsageFacts.of(ext(1_020_000, ContextState.OVER)), {})
        UsageLine(UsageFacts.of(ext(860_000, ContextState.FAILED)), {})
    }
}

@Composable
private fun Label(text: String) {
    Text(text, color = LocalLm.current.accent, style = SmallStyle, modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 2.dp))
}
