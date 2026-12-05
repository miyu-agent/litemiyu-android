package io.github.miyu_agent.litemiyu.ui.chat

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm
import kotlinx.coroutines.delay
import java.util.Locale

/** 用时的写法（miyu-web `lib/format.js`）。 */
object TlTime {
    /** 想完的思考：一位小数「2.3s」。 */
    fun thought(ms: Long): String = String.format(Locale.ROOT, "%.1fs", ms / 1000.0)

    /** 做完的命令（`toolDuration`）：不到一秒「534 ms」，不到十秒「1.5 s」，以上「12 s」。 */
    fun tool(ms: Long): String = when {
        ms < 1_000 -> "${maxOf(1L, ms)} ms"
        ms < 10_000 -> String.format(Locale.ROOT, "%.1f s", ms / 1000.0)
        else -> "${(ms + 500) / 1000} s"
    }

    /** 在想：整秒「12s」。 */
    fun secs(ms: Long): String = "${maxOf(0L, ms) / 1000}s"

    /** 在跑的命令（`jobDuration`）：「12s」「3m 05s」「1h 02m」。 */
    fun job(ms: Long): String {
        val v = maxOf(0L, ms) / 1000
        return when {
            v >= 3600 -> String.format(Locale.ROOT, "%dh %02dm", v / 3600, v % 3600 / 60)
            v >= 60 -> String.format(Locale.ROOT, "%dm %02ds", v / 60, v % 60)
            else -> "${v}s"
        }
    }
}

/** 在走的用时：自己每秒重组一次（只有这一格），不动这一行别的字。 */
@Composable
fun Ticking(since: Long, write: (Long) -> String, style: TextStyle, color: Color, modifier: Modifier = Modifier) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    // 秒数变了跟着共用的表的下一拍写（[AnimClock.atBeat]，和流光同一帧；表停着时马上写）
    val clock = LocalAnimClock.current
    LaunchedEffect(since, clock) {
        val owner = Any()
        while (true) {
            val t = System.currentTimeMillis()
            if (clock == null) now = t else clock.atBeat(owner) { now = System.currentTimeMillis() }
            // 对齐到整秒再走：显示的秒数和真的一致
            delay(1000 - (t - since) % 1000)
        }
    }
    val shown = write(now - since)
    // 量多会话来回切换时走表跳不跳（帮手九十七）：每次写的字
    MotionTrace.frame { "TK $shown" }
    Text(shown, color = color, style = style, maxLines = 1, modifier = modifier)
}

/** 转圈（lucide `loader-circle`，900 毫秒一圈）：只转图层，不重组，拍子是共用的 [AnimClock]；系统移除了动画时不转。 */
@Composable
fun TlSpinner(color: Color, size: Dp = 12.dp) {
    val clock = if (reducedMotion()) null else animClock()
    val t0 = remember { clock?.peek() ?: 0L }
    Icon(
        TlIcons.Loader,
        null,
        tint = color,
        modifier = Modifier.size(size).graphicsLayer {
            rotationZ = clock?.let { ((it.millis - t0).mod(Tl.SPIN_MS.toLong())) * 360f / Tl.SPIN_MS } ?: 0f
        },
    )
}

/**
 * AI 出第一个字之前的三个球（miyu-web `.miyu-run`）：摆成三角，顺时针转一圈 → 聚到中心 → 展开 → 逆时针转一圈 → 聚 → 展开，6 秒一圈。
 * 三个颜色从主题已有的角色取（金 → 警告色、缎带 → 删除色、蓝 → 强调色）。只在画的时候读动画值；系统移除了动画时静止。
 */
@Composable
fun WaitingDots(modifier: Modifier = Modifier) {
    val c = LocalLm.current
    val colors = remember(c) { listOf(c.warn, c.removed, c.accent) }
    val clock = if (reducedMotion()) null else animClock()
    val t0 = remember { clock?.peek() ?: 0L }
    val unit = with(LocalDensity.current) { 1.dp.toPx() } * 0.62f
    Canvas(modifier.size(22.dp, 13.dp).graphicsLayer()) {
        val t = clock?.let { ((it.millis - t0).mod(6000L)) / 6000f } ?: 0f
        val center = Offset(size.width / 2, size.height / 2)
        val turn = spin(t)
        val (gather, scale) = gather(t)
        val corners = listOf(Offset(-8f, 5f), Offset(0f, -7f), Offset(8f, 5f))
        val cos = kotlin.math.cos(Math.toRadians(turn.toDouble())).toFloat()
        val sin = kotlin.math.sin(Math.toRadians(turn.toDouble())).toFloat()
        for ((k, at) in corners.withIndex()) {
            val x = at.x * (1 - gather)
            val y = at.y * (1 - gather)
            val rx = x * cos - y * sin
            val ry = x * sin + y * cos
            drawCircle(colors[k], 3f * unit * scale, center + Offset(rx * unit, ry * unit))
        }
    }
}

/** `mr-spin`：0–25% 顺时针一圈，25–50% 停在 360°，50–75% 逆时针回 0°，75–100% 停着（ease-in-out 用平滑的 S 形近似）。 */
private fun spin(t: Float): Float = when {
    t < 0.25f -> 360f * smooth(t / 0.25f)
    t < 0.5f -> 360f
    t < 0.75f -> 360f * (1 - smooth((t - 0.5f) / 0.25f))
    else -> 0f
}

/** `mr1..3`：37% 和 87% 聚到中心、缩到 0.72，前后 12% 展开回去。交回（聚了几成，缩放）。 */
private fun gather(t: Float): Pair<Float, Float> {
    fun bump(t: Float, at: Float): Float {
        val d = kotlin.math.abs(t - at)
        return if (d >= 0.12f) 0f else smooth(1 - d / 0.12f)
    }
    val g = maxOf(bump(t, 0.37f), bump(t, 0.87f))
    return g to (1 - 0.28f * g)
}

private fun smooth(x: Float): Float = x * x * (3 - 2 * x)
