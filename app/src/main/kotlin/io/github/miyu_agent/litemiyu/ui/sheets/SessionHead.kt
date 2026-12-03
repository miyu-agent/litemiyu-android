package io.github.miyu_agent.litemiyu.ui.sheets

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.engine.OpenSession
import io.github.miyu_agent.litemiyu.ui.chat.Format
import io.github.miyu_agent.litemiyu.ui.chat.SmallStyle
import io.github.miyu_agent.litemiyu.ui.drawer.RenameDialog
import io.github.miyu_agent.litemiyu.ui.markdown.MonoStyle
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm

/**
 * 「这个会话」面板标题下面（照终端 `/status` 的前几行和 miyu-web 的会话状态 `status_box`）：完整的会话编号（点了复制，`-s` 要用它）、
 * 模型（名字 · 供应商 · 窗口 · 思考程度，都读会话的配置项和核心报的用量，同状态行一个来源），再下面对这个会话能做的事：重命名、
 * 导出…（同抽屉里会话的菜单，[LocalSessionActions]）。终端的「预设」这一行没有：核心经 ACP 不报会话用的是哪个预设。
 */
@Composable
fun SessionHeadActions(s: OpenSession, onDismiss: () -> Unit) {
    val c = LocalLm.current
    val actions = LocalSessionActions.current
    val id = s.sessionId ?: return
    var renaming by remember { mutableStateOf(false) }
    // 名字那一列照最长的名字定宽（英文、大字体时「Session ID」不折行），两行对齐（终端 /status 的样子）
    val labels = listOf(stringResource(R.string.status_id), stringResource(R.string.status_model))
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val labelWidth = with(density) { labels.maxOf { measurer.measure(it, SmallStyle).size.width }.toDp() } + 12.dp
    Column(Modifier.padding(top = 8.dp)) {
        KeyRow(labels[0], labelWidth) {
            Text(
                id,
                color = c.text,
                style = MonoStyle,
                modifier = Modifier
                    .then(if (actions != null) Modifier.clickable { actions.copyId(id) } else Modifier)
                    .testTag("sheet_session_id"),
            )
        }
        val m = s.modelOption
        if (m != null) {
            val window = s.sessionUsage?.context?.window ?: s.usage?.size?.takeIf { it > 0 }
            // 思考程度照会话的配置项；是默认那一档（值是空的）的不写（终端 /status 也只在设了时写「思考 …」）
            val effort = s.effort?.takeIf { it.currentValue.isNotEmpty() && it.currentValue != io.github.miyu_agent.litemiyu.acp.ConfigOption.EFFORT_DEFAULT }?.let { e -> e.options.firstOrNull { it.value == e.currentValue }?.name ?: e.currentValue }
            val parts = listOfNotNull(
                m.name,
                m.description?.takeIf { it.isNotBlank() },
                window?.let { stringResource(R.string.status_window, Format.tokens(it)) },
                effort?.takeIf { it.isNotBlank() }?.let { stringResource(R.string.status_effort, it) },
            )
            KeyRow(labels[1], labelWidth) {
                Text(parts.joinToString(" · "), color = c.text, style = SmallStyle, modifier = Modifier.testTag("sheet_model"))
            }
        }
    }
    if (actions == null) return
    Row {
        actions.rename?.let {
            TextButton(onClick = { renaming = true }, modifier = Modifier.testTag("sheet_rename")) { Text(stringResource(R.string.rename)) }
        }
        TextButton(onClick = { onDismiss(); actions.export(id) }, modifier = Modifier.testTag("sheet_export")) {
            Text(stringResource(R.string.export_menu))
        }
    }
    val rename = actions.rename
    if (renaming && rename != null) {
        // 说过话的会话才有可起的标题（同抽屉）
        RenameDialog(s.title, canRetitle = s.items.isNotEmpty(), onDone = { how ->
            renaming = false
            rename(id, how)
        }, onDismiss = { renaming = false })
    }
}

/** 一行：左边暗色的名字（固定宽，终端 `/status` 那样对齐），右边内容（放不下折行）。 */
@Composable
private fun KeyRow(label: String, width: Dp, content: @Composable () -> Unit) {
    Row(verticalAlignment = Alignment.Top, modifier = Modifier.fillMaxWidth().heightIn(min = 28.dp).padding(vertical = 2.dp)) {
        Text(label, color = LocalLm.current.dim, style = SmallStyle, maxLines = 1, modifier = Modifier.width(width))
        Column(Modifier.weight(1f)) { content() }
    }
}
