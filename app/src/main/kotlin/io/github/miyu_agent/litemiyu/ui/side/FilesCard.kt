package io.github.miyu_agent.litemiyu.ui.side

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.engine.StepLines
import io.github.miyu_agent.litemiyu.engine.Subject
import io.github.miyu_agent.litemiyu.ui.LmIcons
import io.github.miyu_agent.litemiyu.ui.chat.tlColors
import io.github.miyu_agent.litemiyu.ui.onLine
import io.github.miyu_agent.litemiyu.ui.rememberLineSlot
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm
import io.github.miyu_agent.litemiyu.ui.theme.Mono

// 「文件修改」那张卡（miyu-web 仪表盘 `view.js` 的 `drawFiles`）：头一行「N 个文件」、右边总的 +a −r；一行一个文件：文件图标、文件名、
// 暗字目录、右边 +n −m；先改的在前，最多露「行数−1」个，多的收成一行「(N)」，展开了最后一行「收起」。点一行开这个文件的差异页。

/** 卡最多露几行（miyu-web 设置 `card_rows` 出厂：后台任务 10、文件修改 10）。 */
internal const val TASK_ROWS = 10
internal const val FILE_ROWS = 10

/**
 * 露哪几个（miyu-web：露「行数−1」个，留一行给「(N)」）：交回露的、收起来的个数、展开着时要不要「收起」那一行。
 */
internal fun <T> shownFiles(files: List<T>, open: Boolean, rows: Int = FILE_ROWS): Triple<List<T>, Int, Boolean> {
    val max = maxOf(1, rows - 1)
    val shown = if (open || files.size <= max) files else files.take(max)
    return Triple(shown, files.size - shown.size, open && files.size > max)
}

/** 头一行标题后面的：「N 个文件」、右边总的 +a −r。 */
@Composable
internal fun RowScope.FilesHead(files: List<SideFacts.Changed>) {
    CardCount(stringResource(R.string.side_files_count, files.size), tag = "side_files_count")
    Lines(files.sumOf { it.added }, files.sumOf { it.removed }, Modifier.padding(end = 6.dp).testTag("side_files_total"), both = true)
}

@Composable
internal fun FilesCardBody(files: List<SideFacts.Changed>, cwd: String, state: SideState, onFile: (String) -> Unit) {
    if (files.isEmpty()) {
        // 只有从加号菜单开到这里、而这个会话还没改过文件时才画这张空卡（miyu-web 放大看那一页的「这个会话还没有改过文件」）
        Text(stringResource(R.string.side_files_empty), color = LocalLm.current.faint, style = CardText, modifier = Modifier.padding(start = 12.dp, end = 12.dp, bottom = 8.dp).testTag("side_files_empty"))
        return
    }
    val (shown, rest, less) = shownFiles(files, state.filesOpen)
    for (f in shown) FileRow(f, cwd, onFile)
    if (rest > 0) {
        FoldRow("($rest)", icon = { Icon(LmIcons.ChevronDown, null, tint = LocalLm.current.faint, modifier = Modifier.size(12.dp)) }, tag = "side_files_more") { state.filesOpen = true }
    } else if (less) {
        FoldRow(stringResource(R.string.side_collapse), icon = { Icon(SideIcons.ChevronUp, null, tint = LocalLm.current.faint, modifier = Modifier.size(12.dp)) }, tag = "side_files_less") { state.filesOpen = false }
    }
}

/** 一行：文件图标、文件名（最多占六成）、暗字目录（工作目录下面的写相对的，同时间线），右边 +n −m。 */
@Composable
private fun FileRow(f: SideFacts.Changed, cwd: String, onFile: (String) -> Unit) {
    val tc = tlColors()
    val rel = when (val r = StepLines.relative(f.path, cwd)) {
        is Subject.Text -> r.text
        Subject.WorkDir -> f.path
    }
    val (dir, name) = SideLists.split(rel)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = CardRow)
            .clickable(role = Role.Button) { onFile(f.path) }
            .padding(start = 12.dp, end = 10.dp)
            .testTag("edited_file"),
    ) {
        // 新建的绿色 file-plus（miyu-web `.dash-file.is-created`）
        Icon(if (f.created) SideIcons.FilePlus else SideIcons.File, null, tint = if (f.created) LocalLm.current.added else tc.soft, modifier = Modifier.size(14.dp))
        NameAndDir(name, dir.trimEnd('/'), Modifier.weight(1f))
        Lines(f.added, f.removed)
    }
}

/**
 * `+n −m`：等宽小字，增绿删红（miyu-web `.dash-lines`）。一行里是 0 的那一半不写；头一行的总数（[both]）两半都写。
 */
@Composable
private fun Lines(added: Int, removed: Int, modifier: Modifier = Modifier, both: Boolean = false) {
    val c = LocalLm.current
    val style = CardText.copy(fontFamily = Mono, fontSize = 11.5.sp)
    Text(
        buildAnnotatedString {
            val plus = both || added > 0
            val minus = both || removed > 0
            if (plus) withStyle(SpanStyle(color = c.added)) { append("+$added") }
            if (plus && minus) append(" ")
            if (minus) withStyle(SpanStyle(color = c.removed)) { append("−$removed") }
        },
        style = style,
        maxLines = 1,
        modifier = modifier.onLine(rememberLineSlot(style)),
    )
}

/** 文件名占先（最多六成，放不下截末尾），剩下的给暗字目录（截中间，留最里面几级；miyu-web `.dash-file-name` `max-width: 60%`）。 */
@Composable
private fun NameAndDir(name: String, dir: String, modifier: Modifier) {
    val c = LocalLm.current
    val dirStyle = CardText.copy(fontSize = 11.5.sp)
    // 两段各放进定死的格子（docs/02 第四节）：名字、目录里有表情、全角字时这一行不变高、字不上下挪
    val nameSlot = rememberLineSlot(CardText)
    val dirSlot = rememberLineSlot(dirStyle)
    Layout(
        content = {
            Text(name, color = c.text, style = CardText, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.onLine(nameSlot))
            Text(dir, color = c.faint, style = dirStyle, maxLines = 1, overflow = TextOverflow.MiddleEllipsis, modifier = Modifier.onLine(dirSlot))
        },
        modifier = modifier,
    ) { (n, d), cs ->
        val gap = 8.dp.roundToPx()
        val free = cs.copy(minWidth = 0)
        val np = n.measure(free.copy(maxWidth = if (dir.isEmpty()) cs.maxWidth else (cs.maxWidth * 0.6f).toInt()))
        val room = (cs.maxWidth - np.width - gap).coerceAtLeast(0)
        val dp = d.measure(free.copy(maxWidth = room))
        val h = maxOf(np.height, dp.height)
        layout(cs.maxWidth, h) {
            np.place(0, (h - np.height) / 2)
            if (dir.isNotEmpty()) dp.place(np.width + gap, (h - dp.height) / 2)
        }
    }
}
