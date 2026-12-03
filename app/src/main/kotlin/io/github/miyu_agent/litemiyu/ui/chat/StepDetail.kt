package io.github.miyu_agent.litemiyu.ui.chat

import android.provider.Settings
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.engine.DiffKind
import io.github.miyu_agent.litemiyu.engine.FileDiff
import io.github.miyu_agent.litemiyu.engine.Step
import io.github.miyu_agent.litemiyu.engine.StepKind
import io.github.miyu_agent.litemiyu.engine.StepStatus
import io.github.miyu_agent.litemiyu.ui.markdown.MonoBox
import io.github.miyu_agent.litemiyu.ui.markdown.MonoStyle
import io.github.miyu_agent.litemiyu.ui.theme.LmColors
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm

/**
 * 点开一步看到的：命令是完整的命令和输出；读写改是完整的路径和差异（或者读到的字）；思考是想的字；被拦下的是原因。
 * 等宽的只有命令、输出、差异。
 */
@Composable
fun StepDetail(step: Step, modifier: Modifier = Modifier) {
    val c = LocalLm.current
    val failed = step.status == StepStatus.FAILED
    Column(modifier.fillMaxWidth()) {
        if (step.kind == StepKind.THOUGHT) {
            Column(Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState())) {
                SelectionContainer { Text(step.text.trim(), color = c.dim, style = SmallStyle) }
            }
            return@Column
        }
        step.refusal?.let {
            Text(stringResource(R.string.not_run, it), color = c.warn, style = SmallStyle, modifier = Modifier.padding(bottom = 6.dp))
        }
        when {
            step.command != null -> Panel {
                SelectionContainer { Text("$ " + step.command, color = c.text, style = MonoStyle) }
            }
            step.path != null -> SelectionContainer {
                Text(step.path, color = c.dim, style = MonoStyle, modifier = Modifier.padding(bottom = 6.dp))
            }
        }
        if (step.diffs.isNotEmpty() && !failed) {
            for (d in step.diffs) DiffView(d, c)
        } else if (step.text.isNotEmpty() && step.refusal == null) {
            Panel { MonoBox(step.text, if (failed) c.error else c.dim, maxHeight = 240) }
        }
    }
}

/** 差异：增、删两种底色（照终端的配色），横向可滚，长的限高。 */
@Composable
private fun DiffView(d: FileDiff, c: LmColors) {
    Panel {
        LazyColumn(
            Modifier
                .heightIn(max = 280.dp)
                .horizontalScroll(rememberScrollState()),
        ) {
            items(d.lines.size) { k ->
                val line = d.lines[k]
                val (mark, fg, bg) = when (line.kind) {
                    DiffKind.ADDED -> Triple("+ ", c.added, c.addedBg)
                    DiffKind.REMOVED -> Triple("- ", c.removed, c.removedBg)
                    DiffKind.SAME -> Triple("  ", c.dim, Color.Transparent)
                }
                Text(mark + line.text, color = fg, style = MonoStyle, softWrap = false, modifier = Modifier.background(bg))
            }
        }
    }
}

@Composable
private fun Panel(content: @Composable () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(bottom = 6.dp)
            .background(MaterialTheme.colorScheme.surfaceContainerLowest, RoundedCornerShape(8.dp))
            .padding(10.dp),
    ) { content() }
}

/**
 * 转动的小圈（一段弧）。转动只改图层的角度，不重组、不重排。系统关了动画时不转（一段静止的弧）。
 */
@Composable
fun Spinner(modifier: Modifier = Modifier.size(16.dp)) {
    val c = LocalLm.current
    val context = LocalContext.current
    val still = remember {
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }
    val angle = if (still) {
        null
    } else {
        rememberInfiniteTransition("spinner").animateFloat(
            0f,
            360f,
            infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Restart),
            "angle",
        )
    }
    Canvas(modifier.graphicsLayer { rotationZ = angle?.value ?: 0f }) {
        val w = size.minDimension * 0.14f
        val inset = Offset(w / 2, w / 2)
        val box = Size(size.width - w, size.height - w)
        drawArc(c.accent.copy(alpha = 0.18f), 0f, 360f, false, inset, box, style = Stroke(w))
        drawArc(c.accent, -90f, 100f, false, inset, box, style = Stroke(w, cap = StrokeCap.Round))
    }
}
