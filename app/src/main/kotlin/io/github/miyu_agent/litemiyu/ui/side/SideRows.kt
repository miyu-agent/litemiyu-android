package io.github.miyu_agent.litemiyu.ui.side

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.dp
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.engine.SessionActivity
import io.github.miyu_agent.litemiyu.engine.StepLines
import io.github.miyu_agent.litemiyu.engine.Subject
import io.github.miyu_agent.litemiyu.ui.chat.SmallStyle
import io.github.miyu_agent.litemiyu.ui.drawer.SessionMark
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm

// 侧边栏后三段（终端 `sidebar/parts.rs` 的 Jumps、`sidebar/files.rs`、`recent.rs`）：一行一项、只写一行，放不下的截掉；行首一格记号。
// 能点的行至少 44dp 高（手指点得着）。

/** 行首那一格的宽（终端两格的记号：「› 」「❱ 」、转圈）。 */
private val MARK = 18.dp

/**
 * 跳转消息：你说过的话，最近的 [SideLists.ROWS] 句，旧的在上、新的在下（同正文）；更早的收成最上面一行「更早的 N 条」，点了全列。
 * 当前这一句（[current]：在最底下是最后一句，往上翻着的是视口最上面那一项往前最近的一句）打头写强调色的「›」（终端 `pointer`）。
 */
@Composable
internal fun JumpRows(said: List<SideFacts.Said>, current: String?, all: Boolean, onAll: () -> Unit, onJump: (String) -> Unit) {
    val c = LocalLm.current
    val (shown, more) = SideLists.tail(said, all)
    if (more > 0) MoreRow(stringResource(R.string.side_more_said, more), "side_jumps_more", onAll)
    for (s in shown) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp).clickable { onJump(s.key) }.testTag("jump_${s.key}"),
        ) {
            Text(if (s.key == current) "›" else "", color = c.accent, style = SmallStyle, modifier = Modifier.width(MARK))
            Text(s.line, color = c.dim, style = SmallStyle, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/**
 * 文件修改：一个一行，文件名（正文色）接淡色的目录（工作目录下面的写相对的，同时间线），右边暗色「+3 -1」；放不下先截目录（截中间，
 * 留下最里面那几级），目录截没了再截文件名。先改的在前，
 * 列 [SideLists.ROWS] 个，多的写「还有 N 个」，点了全列。点一行开这个文件的差异页。
 */
@Composable
internal fun FileRows(files: List<SideFacts.Changed>, cwd: String, all: Boolean, onAll: () -> Unit, onFile: (String) -> Unit) {
    val c = LocalLm.current
    val (shown, more) = SideLists.head(files, all)
    for (f in shown) {
        val rel = when (val r = StepLines.relative(f.path, cwd)) {
            is Subject.Text -> r.text
            Subject.WorkDir -> f.path
        }
        val (dir, name) = SideLists.split(rel)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp).clickable { onFile(f.path) }.testTag("edited_file"),
        ) {
            Box(Modifier.width(MARK))
            NameAndDir(name, dir, Modifier.weight(1f))
            Text(" +${f.added} -${f.removed}", color = c.dim, style = SmallStyle, maxLines = 1)
        }
    }
    if (more > 0) MoreRow(stringResource(R.string.side_more, more), "side_files_more", onAll)
}

/**
 * 最近会话：一行一个（[SideRecent.rows]），行首的记号同左边抽屉（[SessionMark]：在跑的转圈、等你的「?」、做完了没看的点），当前这个没有
 * 别的记号时是强调色的「❱」（终端 `side_here_mark`）；名字当前这个正文色、别的暗色。点一行切过去。
 */
@Composable
internal fun RecentRows(rows: List<SideRecent.Row>, activity: Map<String, SessionActivity>, moving: Boolean, onOpen: (SideRecent.Row) -> Unit) {
    val c = LocalLm.current
    val untitled = stringResource(R.string.untitled)
    for (r in rows) {
        val a = activity[r.info.sessionId]
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp).clickable { onOpen(r) }.testTag("side_recent_${r.info.sessionId}"),
        ) {
            Box(Modifier.width(MARK), contentAlignment = Alignment.CenterStart) {
                if (r.current && a?.let { it.running || it.jobs > 0 || it.waiting } != true) {
                    Text("❱", color = c.accent, style = SmallStyle)
                } else {
                    SessionMark(a, moving, mail = r.info.mail > 0)
                }
            }
            Text(
                r.info.title ?: untitled,
                color = if (r.current) c.text else c.dim,
                style = SmallStyle,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun MoreRow(text: String, tag: String, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp).clickable(onClick = onClick).testTag(tag),
    ) {
        Box(Modifier.width(MARK))
        Text(text, color = LocalLm.current.dim, style = SmallStyle)
    }
}

/** 文件名占先（放不下截末尾），剩下的给目录（截中间）：终端 `files.rs` 的 `row` 先截目录。 */
@Composable
private fun NameAndDir(name: String, dir: String, modifier: Modifier) {
    val c = LocalLm.current
    Layout(
        content = {
            Text(name, color = c.text, style = SmallStyle, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(if (dir.isEmpty()) "" else " $dir", color = c.faint, style = SmallStyle, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
        },
        modifier = modifier,
    ) { (n, d), cs ->
        val free = cs.copy(minWidth = 0)
        val np = n.measure(free)
        val dp = d.measure(free.copy(maxWidth = (cs.maxWidth - np.width).coerceAtLeast(0)))
        layout(cs.maxWidth, maxOf(np.height, dp.height)) {
            np.place(0, 0)
            dp.place(np.width, 0)
        }
    }
}

