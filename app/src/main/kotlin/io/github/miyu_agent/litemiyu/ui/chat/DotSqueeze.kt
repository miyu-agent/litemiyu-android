package io.github.miyu_agent.litemiyu.ui.chat

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.em

/*
 * 分隔用的「·」（U+00B7）在东亚字宽里是「可宽可窄」的字：有的系统字体（项目主人的 vivo 真机上的系统字体）给它全角的宽度，
 * 「 · 」两边看着空得比字宽得多（真机截图 h35/footer-wrap-bad.png：一个「 · 」约 1.6 个字宽）；模拟器上的 Roboto 是窄的。
 * 分隔照终端就是「空格·空格」、不另加间距：量一下这个字，比半角的句点宽得多时，给它负的字距把多出来的收掉（两边均分，点留在中间）。
 */

/** 「·」要收掉多少（像素，≤ 0）：比半角句点宽出一半以上时收到和句点一样宽；不宽的不动。 */
internal fun dotSqueezePx(dot: Float, period: Float): Float = if (period > 0f && dot > period * 1.5f) period - dot else 0f

/** 给「·」用的字距（[style] 这种字下量出来的）；不用收的是空。 */
@Composable
fun rememberDotStyle(style: TextStyle): SpanStyle? {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    return remember(style, measurer, density) {
        // 量十个取平均：单个的宽度是取整过的
        val dot = measurer.measure("··········", style, maxLines = 1, softWrap = false).size.width / 10f
        val period = measurer.measure("..........", style, maxLines = 1, softWrap = false).size.width / 10f
        val cut = dotSqueezePx(dot, period)
        val size = with(density) { style.fontSize.toPx() }
        if (cut == 0f || size <= 0f) null else SpanStyle(letterSpacing = (cut / size).em)
    }
}

/** 接上 [s]，里面的「·」用 [dot] 的字距（空的照原样）。 */
fun AnnotatedString.Builder.appendDotted(s: String, dot: SpanStyle?) {
    if (dot == null) {
        append(s)
        return
    }
    var from = 0
    while (true) {
        val at = s.indexOf('·', from)
        if (at < 0) break
        append(s.substring(from, at))
        withStyle(dot) { append('·') }
        from = at + 1
    }
    append(s.substring(from))
}

/** [s] 里的「·」用 [dot] 的字距。 */
fun dotted(s: String, dot: SpanStyle?): AnnotatedString = buildAnnotatedString { appendDotted(s, dot) }
