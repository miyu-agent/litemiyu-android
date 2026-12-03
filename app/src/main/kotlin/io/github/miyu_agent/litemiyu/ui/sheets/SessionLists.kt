package io.github.miyu_agent.litemiyu.ui.sheets

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.engine.ChatItem
import io.github.miyu_agent.litemiyu.engine.OpenSession
import io.github.miyu_agent.litemiyu.engine.StepLines
import io.github.miyu_agent.litemiyu.engine.StepStatus
import io.github.miyu_agent.litemiyu.engine.Subject
import io.github.miyu_agent.litemiyu.ui.chat.SmallStyle
import io.github.miyu_agent.litemiyu.ui.markdown.BodyStyle
import io.github.miyu_agent.litemiyu.ui.settings.DialogTags
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm

// 输入框「＋」菜单里的两样额外功能（docs/02 第十二节第 5 条）：跳转消息（终端 `/jump`、侧栏「跳转消息」）、文件修改（终端「文件修改」）。
// 各是一个底部面板，原来在「这个会话」面板里。

/** 跳转消息：你说过的每一句一行（第一行），点了跳过去。 */
@Composable
fun JumpSheet(s: OpenSession, onJump: (key: String) -> Unit, onDismiss: () -> Unit) {
    val c = LocalLm.current
    val said = remember(s.items) { s.items.filterIsInstance<ChatItem.User>() }
    ListSheet(stringResource(R.string.jump_to), onDismiss) {
        if (said.isEmpty()) Text(stringResource(R.string.no_messages), color = c.dim, style = SmallStyle)
        for (u in said) {
            Text(
                u.text.lineSequence().firstOrNull().orEmpty(),
                color = c.text,
                style = BodyStyle,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clickable { onJump(u.key) }
                    .testTag("jump_${u.key}")
                    .padding(vertical = 12.dp),
            )
        }
    }
}

/** 文件修改：这个会话改过的文件一行一个，加、删了几行；点一行打开它的差异页（[FileDiffPage]）。 */
@Composable
fun EditsSheet(s: OpenSession, onDismiss: () -> Unit) {
    val c = LocalLm.current
    val files = remember(s.items) { changedFiles(s.items) }
    var diffOf by remember { mutableStateOf<String?>(null) }
    diffOf?.let { p -> FileDiffPage(p, s.cwd, s.items, onDismiss = { diffOf = null }) }
    ListSheet(stringResource(R.string.changed_files), onDismiss) {
        if (files.isEmpty()) Text(stringResource(R.string.no_changed_files), color = c.dim, style = SmallStyle)
        for ((path, counts) in files) {
            // 点一行打开这个文件的差异页（同一文件的几次改动接在一起，终端 /files）
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 44.dp)
                    .clickable { diffOf = path }
                    .testTag("edited_file")
                    .padding(vertical = 2.dp),
            ) {
                // 工作目录下面的写相对路径（同时间线上的那一行）。
                val shown = when (val r = StepLines.relative(path, s.cwd)) {
                    is Subject.Text -> r.text
                    Subject.WorkDir -> path
                }
                Text(shown, color = c.text, style = SmallStyle, maxLines = 1, overflow = TextOverflow.MiddleEllipsis, modifier = Modifier.weight(1f, fill = false))
                Text(" +${counts.first}", color = c.added, style = SmallStyle)
                Text(" −${counts.second}", color = c.removed, style = SmallStyle)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ListSheet(title: String, onDismiss: () -> Unit, content: @Composable () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, modifier = DialogTags, sheetState = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded))) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 24.dp)) {
            Text(title, color = LocalLm.current.accent, style = SmallStyle, modifier = Modifier.padding(bottom = 6.dp))
            content()
        }
    }
}

/** 这个会话改过的文件：路径 → 加、删的行数（成功的写、改才算）。 */
internal fun changedFiles(items: List<ChatItem>): List<Pair<String, Pair<Int, Int>>> {
    val out = LinkedHashMap<String, Pair<Int, Int>>()
    for (item in items) {
        if (item !is ChatItem.Steps) continue
        for (step in item.steps) {
            if (step.status != StepStatus.DONE) continue
            for (d in step.diffs) {
                val (a, r) = out[d.path] ?: (0 to 0)
                out[d.path] = (a + d.added) to (r + d.removed)
            }
        }
    }
    return out.toList()
}
