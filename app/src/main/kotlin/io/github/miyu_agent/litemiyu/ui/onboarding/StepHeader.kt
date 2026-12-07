package io.github.miyu_agent.litemiyu.ui.onboarding

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.engine.OnboardingPlan
import io.github.miyu_agent.litemiyu.ui.LmIcons
import io.github.miyu_agent.litemiyu.ui.chat.SmallStyle
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm

/**
 * 矮窗口里（docs/02 第二十八节第 7 条）步骤条不钉在上面，跟着这一步的内容一起滚：[StepScaffold] 在滚动区的最上面画它。
 * 不是矮窗口、或键盘开着（让出来）时是 null。
 */
val LocalStepHeader = androidx.compose.runtime.compositionLocalOf<(@Composable () -> Unit)?> { null }

/**
 * 首次引导上面的进度（docs/02 第七节第 5 条，照终端的做法写着每一步的名字、现在在哪一步）。
 * 放得下时一排：每一步一个小圆（做过的是勾、这一步是实心的序号、没到的是空心的序号）加名字；放不下（手机竖着的宽度，
 * 六步的中文名字就放不下）时是一条分成几段的进度条，下面一行「第几步，共几步 · 这一步的名字」。
 */
@Composable
fun StepHeader(names: List<String>, at: Int) {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val (n, of) = OnboardingPlan.label(names, at)
    val count = stringResource(R.string.step_count, n, of)
    BoxWithConstraints(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .semantics { contentDescription = "$count · ${names[at]}" }
            .testTag("steps"),
    ) {
        val room = constraints.maxWidth
        // 一排要的宽：名字 + 每一步的圆（18dp）和圆与名字的空（6dp）+ 步与步之间的连线（20dp）。
        val need = remember(names, density) {
            val words = names.sumOf { measurer.measure(it, SmallStyle.copy(fontWeight = FontWeight.Medium)).size.width }
            words + with(density) { (names.size * 24 + (names.size - 1) * 20).dp.roundToPx() }
        }
        if (need <= room) FullRow(names, at) else Compact(names, at, count)
    }
}

@Composable
private fun FullRow(names: List<String>, at: Int) {
    val c = LocalLm.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        names.forEachIndexed { k, name ->
            if (k > 0) {
                Box(Modifier.padding(horizontal = 4.dp).width(12.dp).height(1.dp).background(if (k <= at) c.accent else c.faint))
            }
            Dot(k, at)
            Spacer(Modifier.width(6.dp))
            Text(
                name,
                color = if (k == at) c.text else c.dim,
                style = SmallStyle,
                fontWeight = if (k == at) FontWeight.Medium else null,
                maxLines = 1,
            )
        }
    }
}

/** 一步的小圆：做过的勾、这一步实心带序号、没到的空心带序号。 */
@Composable
private fun Dot(k: Int, at: Int) {
    val c = LocalLm.current
    val onAccent = MaterialTheme.colorScheme.onPrimary
    val m = Modifier.size(18.dp)
    when {
        k < at -> Box(m.background(c.accent, CircleShape), contentAlignment = Alignment.Center) {
            Icon(LmIcons.Check, null, tint = onAccent, modifier = Modifier.size(12.dp))
        }
        k == at -> Box(m.background(c.accent, CircleShape), contentAlignment = Alignment.Center) {
            Text("${k + 1}", color = onAccent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        }
        else -> Box(m.border(1.dp, c.faint, CircleShape), contentAlignment = Alignment.Center) {
            Text("${k + 1}", color = c.dim, fontSize = 11.sp)
        }
    }
}

@Composable
private fun Compact(names: List<String>, at: Int, count: String) {
    val c = LocalLm.current
    Column {
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
            for (k in names.indices) {
                Box(
                    Modifier
                        .weight(1f)
                        .height(4.dp)
                        .background(if (k <= at) c.accent else c.faint.copy(alpha = 0.5f), RoundedCornerShape(2.dp)),
                )
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
            Text(count, color = c.dim, style = SmallStyle)
            Text(" · ", color = c.dim, style = SmallStyle)
            Text(names[at], color = c.text, style = SmallStyle, fontWeight = FontWeight.Medium, maxLines = 1)
        }
    }
}
