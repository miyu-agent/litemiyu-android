package io.github.miyu_agent.litemiyu.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontStyle
import io.github.miyu_agent.litemiyu.markdown.code.Tok

/**
 * Material 的配色里没有的那几样：增删的颜色和底色、错误、警告、成功、暗色的字、代码和链接的颜色、代码着色（[syntax]）。
 * 「简洁」的从 [Simple] 来（[Roles.toSimpleLm]），壁纸的颜色生成的从 [Schemes] 来（[Roles.toLm]）。
 */
@Immutable
data class LmColors(
    val accent: Color,
    val text: Color,
    val dim: Color,
    val faint: Color,
    val panel: Color,
    val added: Color,
    val removed: Color,
    val addedBg: Color,
    val removedBg: Color,
    val error: Color,
    val warn: Color,
    val good: Color,
    val code: Color,
    val link: Color,
    val heading: Color,
    val tableHead: Color,
    val syntax: SyntaxColors,
)

/** 代码着色每一种 [Tok] 的样子（下标是 Tok 的值）：颜色是 [roles]（[Syntax]），注释斜体（同 miyu-web `.tok-c`）。 */
@Immutable
class SyntaxColors(val roles: SyntaxRoles, sem: Semantic) {
    val styles: Array<SpanStyle> = Array(Tok.COUNT) { k ->
        SpanStyle(color = Color(roles.ofTok(k, sem)), fontStyle = if (k == Tok.COMMENT) FontStyle.Italic else null)
    }
}

val LocalLm = staticCompositionLocalOf { Simple.roles(SimpleAccent.DEFAULT, dark = false).toSimpleLm() }

/**
 * 「简洁」的配色（docs/02 第十五节）：中性的灰阶加一个强调色。底、抬高一层的面、线、正文、次要的字、更淡的字六个值是定好的
 * （浅色、深色各一组）；代码块、气泡、抽屉、面板、输入框用到的别的角色都从这几个推出来。强调色是 [SimpleAccent]。
 * 出错、警告、成功、增、删照 miyu-web 默认主题（`theme-default` 的 `danger`、`t_warn`、`t_good`、`diff_add`、`diff_del`），
 * 浅色里警告、成功、增、删在这套底色上对比度不够 4.5:1，调深了一点（原值写在旁边）；增删的底色同 miyu-web 差异行的做法
 * （增 13%、删 12% 叠在底色上）。对比度由 SimpleTest 守着。
 */
object Simple {
    private const val WHITE = 0xFFFFFFFF.toInt()

    private class Base(
        val bg: Int,
        val raised: Int,
        val line: Int,
        val text: Int,
        val dim: Int,
        val faint: Int,
        val low: Int,
        val high: Int,
        val lowest: Int,
        val bright: Int,
        val inverse: Int,
        val inverseText: Int,
        val onAccent: Int,
        val sem: Semantic,
    )

    private val light = Base(
        bg = WHITE,
        raised = 0xFFF4F4F5.toInt(),
        line = 0xFFE4E4E7.toInt(),
        text = 0xFF18181B.toInt(),
        dim = 0xFF52525B.toInt(),
        faint = 0xFF71717A.toInt(),
        low = 0xFFFAFAFA.toInt(),
        high = 0xFFEFEFF1.toInt(),
        lowest = WHITE,
        bright = WHITE,
        inverse = 0xFF27272A.toInt(),
        inverseText = 0xFFF4F4F5.toInt(),
        onAccent = WHITE,
        sem = semantic(
            bg = WHITE,
            added = 0xFF197834.toInt(), // miyu-web #1a7f37
            removed = 0xFFC9212D.toInt(), // miyu-web #cf222e
            error = 0xFFB73D38.toInt(), // miyu-web #c2413b；出错的字也写在删的底色上（核心退出的横幅、删会话的确认）
            warn = 0xFF8E671C.toInt(), // miyu-web #a0741f
            good = 0xFF297D4E.toInt(), // miyu-web #2e8b57
        ),
    )

    private val dark = Base(
        bg = 0xFF111113.toInt(),
        raised = 0xFF1C1C1F.toInt(),
        line = 0xFF2E2E32.toInt(),
        text = 0xFFECECEE.toInt(),
        dim = 0xFFA1A1AA.toInt(),
        faint = 0xFF8B8B93.toInt(),
        low = 0xFF161618.toInt(),
        high = 0xFF242427.toInt(),
        lowest = 0xFF0C0C0E.toInt(),
        bright = 0xFF2E2E32.toInt(),
        inverse = 0xFFECECEE.toInt(),
        inverseText = 0xFF18181B.toInt(),
        onAccent = 0xFF111113.toInt(),
        sem = semantic(
            bg = 0xFF111113.toInt(),
            added = 0xFF3FB950.toInt(),
            removed = 0xFFF85149.toInt(),
            error = 0xFFF7768E.toInt(),
            warn = 0xFFE0AF68.toInt(),
            good = 0xFF9ECE6A.toInt(),
        ),
    )

    private fun semantic(bg: Int, added: Int, removed: Int, error: Int, warn: Int, good: Int) = Semantic(
        added = added,
        removed = removed,
        addedBg = mix(added, bg, 0.13),
        removedBg = mix(removed, bg, 0.12),
        error = error,
        warn = warn,
        good = good,
    )

    /** [a] 占 [t]、[b] 占其余的混色（不透明）。 */
    fun mix(a: Int, b: Int, t: Double): Int {
        fun ch(shift: Int) = (((a shr shift) and 0xFF) * t + ((b shr shift) and 0xFF) * (1 - t)).let { Math.round(it).toInt() }
        return Tones.argb(ch(16), ch(8), ch(0))
    }

    /** 底色（窗口、启动时露出来的那一点要和它一致）。 */
    fun background(dark: Boolean): Int = if (dark) this.dark.bg else light.bg

    /** 强调色 [accent] 在 [dark] 明暗下的一整套。 */
    fun roles(accent: SimpleAccent, dark: Boolean): Roles {
        val b = if (dark) this.dark else light
        val a = accent.color(dark)
        val soft = mix(a, b.bg, if (dark) 0.18 else 0.12)
        return Roles(
            primary = a, onPrimary = b.onAccent, primaryContainer = soft, onPrimaryContainer = b.text,
            inversePrimary = accent.color(!dark),
            // 选中的小按钮（输入类型、思考程度的默认样子）用淡的强调底，同 miyu-web 的 --accent-soft
            secondary = b.dim, onSecondary = b.bg, secondaryContainer = soft, onSecondaryContainer = b.text,
            tertiary = a, onTertiary = b.onAccent, tertiaryContainer = soft, onTertiaryContainer = b.text,
            error = b.sem.error, onError = b.onAccent,
            errorContainer = mix(b.sem.error, b.bg, if (dark) 0.18 else 0.12), onErrorContainer = b.text,
            background = b.bg, onBackground = b.text,
            surface = b.bg, onSurface = b.text,
            surfaceVariant = b.raised, onSurfaceVariant = b.dim,
            inverseSurface = b.inverse, inverseOnSurface = b.inverseText,
            outline = b.faint, outlineVariant = b.line,
            surfaceBright = b.bright, surfaceDim = if (dark) b.bg else b.line,
            surfaceContainerLowest = b.lowest, surfaceContainerLow = b.low, surfaceContainer = b.raised,
            surfaceContainerHigh = b.high, surfaceContainerHighest = b.line,
            faint = b.faint,
            sem = b.sem,
        )
    }
}

/**
 * 「简洁」那一套里 LiteMiyu 自己要的那几样：同 miyu-web 默认主题，标题、代码的字用正文色，表头用次要的字，链接用强调色
 * （灰阶加一个强调色，不另起颜色）。
 */
fun Roles.toSimpleLm(dark: Boolean = Tones.tone(background) < 50): LmColors = LmColors(
    accent = Color(primary),
    text = Color(onSurface),
    dim = Color(onSurfaceVariant),
    faint = Color(faint),
    panel = Color(surfaceContainer),
    added = Color(sem.added),
    removed = Color(sem.removed),
    addedBg = Color(sem.addedBg),
    removedBg = Color(sem.removedBg),
    error = Color(sem.error),
    warn = Color(sem.warn),
    good = Color(sem.good),
    code = Color(onSurface),
    link = Color(primary),
    heading = Color(onSurface),
    tableHead = Color(onSurfaceVariant),
    syntax = SyntaxColors(Syntax.simple(this, dark), sem),
)
