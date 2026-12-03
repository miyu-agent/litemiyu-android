package io.github.miyu_agent.litemiyu.ui.chat

import android.graphics.BitmapFactory
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File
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
fun Ticking(since: Long, write: (Long) -> String, style: TextStyle, color: Color) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(since) {
        while (true) {
            now = System.currentTimeMillis()
            // 对齐到整秒再走：显示的秒数和真的一致
            delay(1000 - (now - since) % 1000)
        }
    }
    Text(write(now - since), color = color, style = style, maxLines = 1)
}

/** 转圈（lucide `loader-circle`，900 毫秒一圈）：只转图层，不重组；系统移除了动画时不转。 */
@Composable
fun TlSpinner(color: Color, size: Dp = 12.dp) {
    val still = reducedMotion()
    val angle = if (still) null else rememberInfiniteTransition("spin").animateFloat(
        0f, 360f, infiniteRepeatable(tween(Tl.SPIN_MS, easing = LinearEasing), RepeatMode.Restart), "angle",
    )
    Icon(TlIcons.Loader, null, tint = color, modifier = Modifier.size(size).graphicsLayer { rotationZ = angle?.value ?: 0f })
}

/**
 * AI 出第一个字之前的三个球（miyu-web `.miyu-run`）：摆成三角，顺时针转一圈 → 聚到中心 → 展开 → 逆时针转一圈 → 聚 → 展开，6 秒一圈。
 * 三个颜色从主题已有的角色取（金 → 警告色、缎带 → 删除色、蓝 → 强调色）。只在画的时候读动画值；系统移除了动画时静止。
 */
@Composable
fun WaitingDots(modifier: Modifier = Modifier) {
    val c = LocalLm.current
    val colors = remember(c) { listOf(c.warn, c.removed, c.accent) }
    val still = reducedMotion()
    val p = if (still) null else rememberInfiniteTransition("dots").animateFloat(
        0f, 1f, infiniteRepeatable(tween(6000, easing = LinearEasing), RepeatMode.Restart), "t",
    )
    val unit = with(LocalDensity.current) { 1.dp.toPx() } * 0.62f
    Canvas(modifier.size(22.dp, 13.dp)) {
        val t = p?.value ?: 0f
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

/**
 * 读图片的一步下面的小图：照本地的路径按显示的大小降采样解码（只读这一个文件，读不了的不画）。
 * [max] 是最长边多少。
 */
@Composable
fun LocalThumb(path: String, max: Dp, modifier: Modifier = Modifier) {
    val px = with(LocalDensity.current) { max.roundToPx() }
    val bitmap by produceState<ImageBitmap?>(null, path, px) {
        value = withContext(Dispatchers.IO) { decodeScaled(path, px) }
    }
    val b = bitmap ?: return
    Box(modifier) {
        Image(
            b,
            null,
            contentScale = ContentScale.Fit,
            modifier = Modifier.widthIn(max = max).heightIn(max = max).clip(RoundedCornerShape(6.dp)),
        )
    }
}

private fun decodeScaled(path: String, max: Int): ImageBitmap? = runCatching {
    val f = File(path)
    if (!f.isFile) return@runCatching null
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(path, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null
    var sample = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= max) sample *= 2
    BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample })?.asImageBitmap()
}.getOrNull()
