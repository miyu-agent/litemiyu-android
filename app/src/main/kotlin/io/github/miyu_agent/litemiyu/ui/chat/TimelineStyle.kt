package io.github.miyu_agent.litemiyu.ui.chat

import android.provider.Settings
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.foundation.text.BasicText
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.LinearGradientShader
import androidx.compose.ui.graphics.Shader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm
import io.github.miyu_agent.litemiyu.ui.theme.Mono

/**
 * 时间线的尺寸、颜色、动画（照 miyu-web `styles/timeline.css`，手机上的换算见 h26 的 port-notes）：没有底色和框，几行小一号、
 * 暗一点的字，左边一列小图标，一根细竖线穿过图标那一列。颜色不新定，从主题已有的角色混。
 */
object Tl {
    /** 左边一列（图标那一列）多宽、图标多大、图标后面空多少、细节缩进多少、一行多高。 */
    val Col = 18.dp
    val Icon = 14.dp
    val Gap = 4.dp
    val Indent = 26.dp
    val Row = 30.dp

    /** 一段展开、收起（`fold_ms`）和一步展开、收起（`step_ms`）多长；新来的一步、收起那一行的字淡入多长。 */
    const val FOLD_MS = 380
    const val STEP_MS = 320
    const val FADE_MS = 450

    /** 流光、呼吸一圈多长；转圈一圈多长。 */
    const val SHIMMER_MS = 1600
    const val SPIN_MS = 900

    /** miyu-web 的 `--tl-ease`。 */
    val Ease = CubicBezierEasing(0.22f, 0.61f, 0.36f, 1f)

    /** 一行的字：600 粗（`--timeline-font`）；对象、那一小段 400 粗。 */
    val Base = TextStyle(fontSize = 13.sp, lineHeight = 19.sp, fontWeight = FontWeight.SemiBold)
    val Soft = TextStyle(fontSize = 13.sp, lineHeight = 19.sp, fontWeight = FontWeight.Normal)

    /**
     * 一步的名字、摘要那一行（docs/02 第八节第 1 条，项目主人 2026-12-05「没有区分度」）：和后面几段一样暗一档；甲不加粗，乙中等粗细
     * （[TlLook]）。
     */
    val Name: TextStyle get() = if (TlLook.b) Soft.copy(fontWeight = FontWeight.Medium) else Soft
    val Mono = TextStyle(fontFamily = io.github.miyu_agent.litemiyu.ui.theme.Mono, fontSize = 12.sp, lineHeight = 19.sp)

    /** 用时：等宽的小字。 */
    val Time = TextStyle(fontFamily = io.github.miyu_agent.litemiyu.ui.theme.Mono, fontSize = 11.5.sp, lineHeight = 19.sp)

    /** 细节里的小标签（「参数」「结果」）。 */
    val Label = TextStyle(fontSize = 11.sp, lineHeight = 15.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.2.sp)

    /** 细节里的等宽字。 */
    val Pre = TextStyle(fontFamily = io.github.miyu_agent.litemiyu.ui.theme.Mono, fontSize = 12.sp, lineHeight = 19.sp)

    /**
     * 后台命令的输出页里完整的命令和输出（[io.github.miyu_agent.litemiyu.ui.side.JobOutputPage]）：等宽的小字，行高比 [Pre] 松一点。
     * 原来是时间线里命令头几行用的，时间线改版（进行中只有一行）以后那里不用了，输出页接着用。
     */
    val Command = TextStyle(fontFamily = io.github.miyu_agent.litemiyu.ui.theme.Mono, fontSize = 12.sp, lineHeight = 20.sp)
}

/**
 * 摘要行和正文怎么拉开（docs/02 第八节第 1 条第 7 点，等项目主人在两种里选）：甲（默认）整行暗一档、不加粗，一段上下 2dp；
 * 乙名字中等粗细、整行暗一档，一段上下 6dp。乙只在 debug 包里截图对比时打开（`adb shell setprop log.tag.LmTlLook DEBUG`，重开应用）。
 */
object TlLook {
    val b: Boolean by lazy { io.github.miyu_agent.litemiyu.BuildConfig.DEBUG && android.util.Log.isLoggable("LmTlLook", android.util.Log.DEBUG) }

    /** 一段上下空多少。 */
    val pad get() = if (b) 6.dp else 2.dp
}

/** 时间线的几种颜色：照 miyu-web 从正文色和底色现混（`--tl-soft` 62%、`--tl-think` 74%）。 */
@Immutable
data class TlColors(val text: Color, val soft: Color, val think: Color, val rail: Color, val faint: Color, val bodyBg: Color, val bodyLine: Color)

@Composable
fun tlColors(): TlColors {
    val c = LocalLm.current
    val bg = MaterialTheme.colorScheme.background
    return remember(c, bg) {
        TlColors(
            text = c.text,
            soft = lerp(bg, c.text, 0.62f),
            think = lerp(bg, c.text, 0.74f),
            rail = lerp(bg, c.text, 0.16f),
            faint = c.faint,
            bodyBg = c.text.copy(alpha = 0.05f),
            bodyLine = c.text.copy(alpha = 0.12f),
        )
    }
}

/** 系统的「移除动画」（开发者选项、无障碍里的「移除动画」都把这个比例设成 0）：为真时动画都直接到位。 */
@Composable
fun reducedMotion(): Boolean {
    val context = LocalContext.current
    return remember {
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }
}

/**
 * 流光：字的颜色是一道渐变，从左往右扫（CSS 的渐变加 `background-clip: text`）。时间线里「正在思考」的名字和输入框上面的运行状态行
 * 共用这一个，各用各的参数（[Shimmer.timeline]、[Shimmer.pulse]）。
 *
 * 渐变宽是字宽的 [widthFactor] 倍，[stops] 是渐变上「底色 → 亮色 → 底色」三处的位置；一趟 [periodMs] 毫秒，渐变的左边从
 * [from] 倍字宽走到 [to] 倍字宽（照 CSS 的 `background-position` 换算）；[repeat] 为真时渐变左右接着重复。
 */
@Immutable
data class Shimmer(
    val base: Color,
    val peak: Color,
    val stops: Triple<Float, Float, Float>,
    val widthFactor: Float,
    val from: Float,
    val to: Float,
    val periodMs: Int,
    val repeat: Boolean,
) {
    companion object {
        /** miyu-web `tl-shimmer`：「字色 30% → 强调色 50% → 字色 70%」，两倍宽，1.6 秒，position 0 → -200%。 */
        fun timeline(text: Color, accent: Color) = Shimmer(text, accent, Triple(0.3f, 0.5f, 0.7f), 2f, 0f, 2f, Tl.SHIMMER_MS, true)

        /**
         * miyu-web `pulse` 包：底色是强调色压暗（85%，`dim`），亮光是强调色往白里偏（35%，`lift`）；亮带 45%–55%，2.5 倍宽，
         * 3 秒一趟，position 100% → 0%。
         */
        fun pulse(accent: Color) = Shimmer(
            lerp(Color.Black, accent, 0.85f), lerp(accent, Color.White, 0.35f), Triple(0.45f, 0.5f, 0.55f), 2.5f, -1.5f, 0f, 3000, false,
        )
    }
}

/**
 * 带流光的一行字：字照常排一次，画的时候用一道横着移动的渐变当字的颜色（照 [spec]）。
 *
 * 省在哪里（h32 真机上量的）：原来是把字画进一块离屏的图层、再盖一层渐变（SrcIn），每一帧都要离屏合成一次；现在渐变就是画字用的
 * 着色器，每一拍只挪着色器的位置、重画这一小块（自己一个图层），不离屏、不重组、不重排。拍子是共用的 [AnimClock]（每秒 [AnimClock.FPS] 拍）。
 *
 * [restartKey] 变了流光从头扫（运行状态行换了词）。[cut] 给了时，每一拍只画前 cut(这一趟走到哪) 个字（运行状态行后面跟着流光轮的点），
 * 没画的那几个字照样占着地方。[on] 为假或者系统移除了动画时照原样画字（底色，[cut] 不生效、整句都画）。
 */
@Composable
fun ShimmerText(
    text: String,
    spec: Shimmer,
    style: TextStyle,
    modifier: Modifier = Modifier,
    on: Boolean = true,
    restartKey: Any? = null,
    cut: ((Float) -> Int)? = null,
    trace: Boolean = false,
) {
    if (!on || reducedMotion()) {
        BasicText(text, modifier, style.copy(color = spec.base), overflow = TextOverflow.Ellipsis, maxLines = 1)
        return
    }
    val clock = animClock()
    val t0 = remember(restartKey) { clock.peek() }
    val brush = remember(spec) { MovingGradient(spec) }
    if (trace && MotionTrace.on) brush.traced = true
    val laid = remember { arrayOfNulls<TextLayoutResult>(1) }
    BasicText(
        text,
        modifier
            .traceThink(ThinkTrace.name, trace)
            .graphicsLayer()
            .drawWithContent {
                val phase = ((clock.millis - t0).mod(spec.periodMs.toLong())) / spec.periodMs.toFloat()
                brush.moveTo(phase)
                if (brush.traced) {
                    ThinkTrace.phase = phase
                    ThinkTrace.nameDraws++
                }
                val n = cut?.invoke(phase)
                val r = laid[0]
                if (n != null && r != null && n < r.layoutInput.text.length) {
                    clipRect(right = r.getHorizontalPosition(n, usePrimaryDirection = true)) { this@drawWithContent.drawContent() }
                } else {
                    drawContent()
                }
            },
        style.copy(brush = brush),
        onTextLayout = { laid[0] = it },
        overflow = TextOverflow.Ellipsis,
        maxLines = 1,
    )
}

/**
 * 流光的渐变（CSS 的 `background-clip: text` 加移动的 `background-position`）：着色器只建一次（字的大小变了才重建），每一拍只改它的
 * 平移（[moveTo]）。
 */
private class MovingGradient(private val spec: Shimmer) : ShaderBrush() {
    private var shader: Shader? = null
    private var width = 0f
    private val matrix = android.graphics.Matrix()

    /** 量的时候（[ThinkTrace]）：在想的那一步的名字，建着色器时记一次。 */
    var traced = false

    override fun createShader(size: Size): Shader {
        if (traced) ThinkTrace.shaders++
        width = size.width
        val g = width * spec.widthFactor
        val (a, b, c) = spec.stops
        return LinearGradientShader(
            from = Offset.Zero,
            to = Offset(g, 0f),
            colors = listOf(spec.base, spec.base, spec.peak, spec.base, spec.base),
            colorStops = listOf(0f, a, b, c, 1f),
            tileMode = if (spec.repeat) TileMode.Repeated else TileMode.Clamp,
        ).also { shader = it; moveTo(0f) }
    }

    /** 走到这一趟的 [phase]（0～1）：渐变的左边从 from 倍字宽走到 to 倍字宽。 */
    fun moveTo(phase: Float) {
        val s = shader ?: return
        matrix.setTranslate(width * (spec.from + (spec.to - spec.from) * phase), 0f)
        s.setLocalMatrix(matrix)
    }
}

/** 呼吸（miyu-web `tl-breathe`：1.6 秒一圈，中间透明度到 0.35）：只改图层的透明度，拍子是共用的 [AnimClock]。 */
fun Modifier.breathe(on: Boolean): Modifier = if (!on) this else composed {
    if (reducedMotion()) return@composed this
    val clock = animClock()
    val t0 = remember { clock.peek() }
    traceThink(ThinkTrace.icon).graphicsLayer {
        // 0 → 1 → 0 的三角波，一圈 SHIMMER_MS
        val x = ((clock.millis - t0).mod(Tl.SHIMMER_MS.toLong())) / Tl.SHIMMER_MS.toFloat()
        val tri = if (x < 0.5f) x * 2 else 2 - x * 2
        alpha = 1f - 0.65f * tri
        if (MotionTrace.on) ThinkTrace.breathe = alpha
    }
}

/** 对话页上普通字体的小字（冻结提示、排队的那一行）。 */
val LabelStyle = TextStyle(fontSize = 14.sp, lineHeight = 20.sp)

/** 正文里其余的小字（提示、出错的那一句）。 */
val SmallStyle = TextStyle(fontSize = 13.sp, lineHeight = 18.sp)
