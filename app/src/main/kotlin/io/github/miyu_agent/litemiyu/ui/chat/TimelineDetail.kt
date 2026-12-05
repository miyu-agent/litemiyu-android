package io.github.miyu_agent.litemiyu.ui.chat

import androidx.compose.foundation.layout.Arrangement
import io.github.miyu_agent.litemiyu.media.shownPictures
import io.github.miyu_agent.litemiyu.ui.media.PictureThumb
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.engine.DiffKind
import io.github.miyu_agent.litemiyu.engine.FileDiff
import io.github.miyu_agent.litemiyu.engine.Step
import io.github.miyu_agent.litemiyu.engine.StepKind
import io.github.miyu_agent.litemiyu.engine.StepLines
import io.github.miyu_agent.litemiyu.engine.Subject
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm

/**
 * 点开一步看到的细节（miyu-web `.tl-body` 和 `words.js` 的 `details`）：一块很淡的底、圆角，里面一段一段，每段一个小标签
 * （「参数」「结果」）和等宽的字，段之间一条细线。命令的全文写进「参数」；写入、编辑是差异卡片，做成了不写结果；
 * 被核心拦下的写为什么；读图片、结果里带图的在这里出图（那一行下面不再接小图）。
 */
@Composable
fun StepBody(step: Step, cwd: String, modifier: Modifier = Modifier) {
    val tc = tlColors()
    val c = LocalLm.current
    val failed = StepLines.failed(step)
    val sections = ArrayList<@Composable () -> Unit>()
    // 命令本身（那一行下面不再写头几行，docs/02 第八节第 1 条，项目主人 2026-12-05）：点开看到命令和已经出来的输出
    val command = step.command?.trimEnd()?.takeIf { it.isNotEmpty() && step.kind == StepKind.COMMAND }
    if (command != null) {
        sections += { Section(stringResource(R.string.tl_args), command, tc.text) }
    }
    step.refusal?.let { why -> sections += { Section(stringResource(R.string.tl_result), stringResource(R.string.not_run, why), c.error, mono = false) } }
    val diffs = step.diffs.takeIf { it.isNotEmpty() && step.kind == StepKind.EDIT }
    if (diffs != null) {
        for (d in diffs) sections += { DiffCard(d, step, cwd) }
    }
    val output = step.text.trimEnd()
    if (output.isNotEmpty() && step.refusal == null && (diffs == null || failed)) {
        sections += { Section(stringResource(R.string.tl_result), output, if (failed) c.error else tc.text) }
    }
    val pics = step.shownPictures()
    if (pics.isNotEmpty()) {
        sections += { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { for (p in pics) PictureThumb(p, maxWidth = 280.dp, maxHeight = 240.dp) } }
    }
    if (sections.isEmpty()) return
    Column(
        modifier
            .fillMaxWidth()
            .background(tc.bodyBg, RoundedCornerShape(8.dp))
            .padding(horizontal = 10.dp, vertical = 9.dp),
    ) {
        for ((k, s) in sections.withIndex()) {
            if (k > 0) HorizontalDivider(Modifier.padding(vertical = 9.dp), thickness = 1.dp, color = tc.bodyLine)
            s()
        }
    }
}

@Composable
private fun Section(label: String, text: String, color: Color, mono: Boolean = true) {
    val tc = tlColors()
    Column {
        Text(label.uppercase(), color = tc.faint, style = Tl.Label, modifier = Modifier.padding(bottom = 3.dp))
        Column(Modifier.heightIn(max = 300.dp).verticalScroll(rememberScrollState())) {
            SelectionContainer { Text(text, color = color, style = if (mono) Tl.Pre else Tl.Soft) }
        }
    }
}

/**
 * 差异卡片（miyu-web `diffCard`）：头一行「修改」「新建」、路径、`+N −N`；下面一行一行，加的绿底 `+`、删的红底 `−`。
 * 横着放不下的折行；长的限高，在卡片里滚（[limitHeight] 为假时不限）。
 */
@Composable
internal fun DiffCard(d: FileDiff, step: Step, cwd: String, limitHeight: Boolean = true) {
    val c = LocalLm.current
    val tc = tlColors()
    val created = step.tool == "write" && d.removed == 0
    val path = when (val r = StepLines.relative(d.path, cwd)) {
        Subject.WorkDir -> d.path
        is Subject.Text -> r.text
    }
    Column(Modifier.fillMaxWidth().background(c.panel, RoundedCornerShape(8.dp))) {
        Row(Modifier.padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 7.dp)) {
            Text(
                stringResource(if (created) R.string.tl_created else R.string.tl_changed),
                color = if (created) c.added else tc.soft,
                style = Tl.Soft.copy(fontWeight = FontWeight.SemiBold),
            )
            Text(
                path,
                color = tc.text,
                style = Tl.Mono,
                maxLines = 1,
                overflow = TextOverflow.MiddleEllipsis,
                modifier = Modifier.padding(horizontal = 8.dp).weight(1f),
            )
            Text("+${d.added}", color = c.added, style = Tl.Mono.copy(fontWeight = FontWeight.SemiBold))
            Text(" −${d.removed}", color = c.removed, style = Tl.Mono.copy(fontWeight = FontWeight.SemiBold))
        }
        // 整屏的文件修改页（「这个会话」里点一个文件，ui/sheets/FileDiffPage.kt）不限高：页面自己滚
        Column((if (limitHeight) Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState()) else Modifier).padding(bottom = 4.dp)) {
            for (line in d.lines) {
                val (mark, fg, bg) = when (line.kind) {
                    DiffKind.ADDED -> Triple("+", c.added, c.added.copy(alpha = 0.13f))
                    DiffKind.REMOVED -> Triple("−", c.removed, c.removed.copy(alpha = 0.12f))
                    DiffKind.SAME -> Triple(" ", tc.soft, Color.Transparent)
                }
                Row(Modifier.fillMaxWidth().background(bg)) {
                    Text(mark, color = fg, style = Tl.Pre, modifier = Modifier.width(22.dp).padding(start = 8.dp))
                    Text(
                        line.text,
                        color = if (line.kind == DiffKind.SAME) tc.soft else tc.text,
                        style = Tl.Pre,
                        modifier = Modifier.padding(end = 12.dp),
                    )
                }
            }
        }
    }
}
