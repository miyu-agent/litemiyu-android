package io.github.miyu_agent.litemiyu.ui.chat

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.text.TextLayoutResult
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest

/**
 * 出字时的淡入（docs/02 第七节第 8 条）：正在长的那一段，新到的字从底色里淡出来（[FADE_MS]），不是整段闪。
 *
 * 为了不让流式变卡，做法只碰「画」这一步，不碰排版：
 * - 字照旧一次排好（Text 的排版不变，也不改字的颜色——改 span 的颜色会让 Text 重新排版）。
 * - 排好以后（onTextLayout）记下这一次新多出来的那一截 [start, end)；画的时候先画字，再在这一截的字形框
 *   （TextLayoutResult.getPathForRange）上盖一层底色，透明度从 1 降到 0，字就从底色里淡出来。
 * - 淡入的那 180 毫秒里分几步重画这一段（读的是 [frame]，只让画这一步失效），不重组、不重排。
 * 50 毫秒来一截字，同时在淡的最多三四截，各自照自己开始的时间算透明度。
 */
class TextFade(private val background: Color) {
    private class Seg(val start: Int, val end: Int) {
        var startedAt = -1L
        var path: Path? = null
    }

    private var layout: TextLayoutResult? = null
    private var length = 0
    private val segs = ArrayList<Seg>()

    /** 有新的一截要淡入时加一：动画的循环照它醒来。 */
    private var generation by mutableIntStateOf(0)

    /** 这一帧的时间：画的时候读它，所以每一帧只让画失效。 */
    private var frame by mutableLongStateOf(0L)

    val onLayout: (TextLayoutResult) -> Unit = { r ->
        val len = r.layoutInput.text.length
        when {
            len > length -> {
                segs += Seg(length, len)
                generation++
            }
            // 字变短了（这一块被换掉了）：不淡了。
            len < length -> segs.clear()
        }
        length = len
        if (layout !== r) {
            layout = r
            // 换了排版（多了字、折行变了）：每一截的字形框重新取。
            for (s in segs) s.path = null
        }
    }

    val modifier: Modifier = Modifier.drawWithContent {
        drawContent()
        drawMask(this)
    }

    private fun drawMask(scope: DrawScope) {
        val now = frame
        val r = layout ?: return
        if (segs.isEmpty()) return
        for (s in segs) {
            if (s.startedAt < 0) {
                // 还没轮到第一帧：整截先盖住，免得先闪一下全亮的字。
                scope.drawPath(pathOf(s, r) ?: continue, background)
                continue
            }
            val alpha = 1f - (now - s.startedAt) / (FADE_MS * 1_000_000f)
            if (alpha <= 0f) continue
            scope.drawPath(pathOf(s, r) ?: continue, background.copy(alpha = alpha.coerceAtMost(1f)))
        }
    }

    private fun pathOf(s: Seg, r: TextLayoutResult): Path? {
        s.path?.let { return it }
        val n = r.layoutInput.text.length
        if (s.start >= n) return null
        return r.getPathForRange(s.start, minOf(s.end, n)).also { s.path = it }
    }

    /** 一帧：没开始的从这一帧算起，淡完的去掉。交回还有没有在淡的。 */
    private fun tick(t: Long): Boolean {
        for (s in segs) if (s.startedAt < 0) s.startedAt = t
        segs.removeAll { t - it.startedAt >= FADE_MS * 1_000_000L }
        frame = t
        return segs.isNotEmpty()
    }

    /**
     * 每 [STEP_MS] 毫秒走一步（不是每一帧）：流式时字本来就 50 毫秒来一截，淡入的几步和来字的那一帧多半凑在同一帧里画，
     * 不额外多出一串每秒 60 帧的重画（模拟器上量过：跟着每一帧走时帧数多了约四成）。没有在淡的就睡，有新的一截再醒来。
     */
    suspend fun run() {
        snapshotFlow { generation }.collectLatest {
            var more = withFrameNanos { tick(it) }
            while (more) {
                delay(STEP_MS)
                more = withFrameNanos { tick(it) }
            }
        }
    }

    companion object {
        const val FADE_MS = 180
        private const val STEP_MS = 45L
    }
}

/** 正在长的那一段用的淡入；[on] 为假（系统「移除动画」）时是 null，什么都不做。 */
@Composable
fun rememberTextFade(on: Boolean, background: Color): TextFade? {
    if (!on) return null
    val fade = remember(background) { TextFade(background) }
    LaunchedEffect(fade) { fade.run() }
    return fade
}
