package io.github.miyu_agent.litemiyu.ui.theme

import io.github.miyu_agent.litemiyu.ui.theme.Tones.solve

/**
 * 从一个颜色（壁纸的主色、自选的强调色）生成一整套配色（docs/02 第七节第 8 条）。不加 material-color-utilities 之类的库：
 * 照 Material 3「tonal spot」的做法自己做一个够用的——
 *
 * - 五个色调盘：主色（种子的色相、中等彩度）、次要（同色相、低彩度）、第三（色相转 60°）、中性（很低的彩度，带一点种子的色相）、
 *   中性变体（比中性多一点彩度）。色相、彩度用 OKLCH，色调用 L*（[Tones]）。
 * - 各个角色照 Material 3 的色调取：浅色 primary 40、onPrimary 100、container 90、onContainer 10、surface 98、onSurface 10……；
 *   深色 primary 80、onPrimary 20、container 30、onContainer 90、surface 6、onSurface 90……（见 [light]、[dark]）。
 *   色调差够大，对比度就有保证（正文对底色 4.5:1 以上），JVM 测试逐项守着。
 * - 有含义的颜色（增、删、错误、警告、成功）色相固定（照终端内置配色的绿、红、琥珀），只按明暗取色调，不随种子变，
 *   所以强调色怎么换都认得出来（[semantic]）。
 * - 种子几乎是灰的（灰色的壁纸）：整套也几乎是灰的，只留一点点颜色；彩度低到看不出色相时用偏冷的灰。
 *
 * 同一个种子在哪个 Android 版本上算出来都一样（纯计算，不用系统的动态配色），这是「同一张壁纸各个版本效果一致」的根本。
 */
object Schemes {
    /** 有含义的颜色的色相（OKLCH，度）：取自终端内置配色（Tokyo Night）的绿 #9ECE6A、红 #F7768E、琥珀 #E0AF68。 */
    const val GREEN_HUE = 130.0
    const val RED_HUE = 11.0
    const val AMBER_HUE = 75.0

    /** 彩度低于这个的种子算「几乎是灰的」。 */
    const val MUTED_CHROMA = 0.03

    /** 彩度低于这个的种子看不出色相：色相用偏冷的 265°。 */
    const val GRAY_CHROMA = 0.01
    private const val GRAY_HUE = 265.0

    /** 自选强调色：色相滑条上的颜色、预设的颜色都用这个彩度和色调做种子。 */
    private const val ACCENT_CHROMA = 0.16
    private const val ACCENT_TONE = 55.0

    /**
     * 预设的强调色（色相，OKLCH 的度）：彼此至少隔 25°，避开和错误色太近的纯红（红换成偏粉的玫红和偏橙的珊瑚）。
     * 第一个是内置配色的淡紫，名字在资源里（accent_preset_*），次序和这里一样。
     */
    val PRESET_HUES = listOf(300.0, 270.0, 245.0, 215.0, 185.0, 150.0, 110.0, 70.0, 40.0, 355.0)

    private class Palette(val hue: Double, val chroma: Double) {
        fun tone(t: Double): Int = solve(hue, chroma, t)
    }

    private fun primaryPalette(seed: Int): Palette {
        val lch = Tones.oklch(seed)
        return Palette(if (lch.c < GRAY_CHROMA) GRAY_HUE else lch.h, if (lch.c < MUTED_CHROMA) 0.035 else 0.12)
    }

    /** 种子在 [dark] 明暗下的主色（和 [fromSeed] 的 primary 一样；选项旁边的色块用，不用生成整套）。 */
    fun primaryOf(seed: Int, dark: Boolean): Int = primaryPalette(seed).tone(if (dark) 80.0 else 40.0)

    /** 种子 [seed] 在 [dark] 明暗下的一整套配色。 */
    fun fromSeed(seed: Int, dark: Boolean): Roles {
        val lch = Tones.oklch(seed)
        val muted = lch.c < MUTED_CHROMA
        val gray = lch.c < GRAY_CHROMA
        val hue = if (gray) GRAY_HUE else lch.h
        val p = primaryPalette(seed)
        val s = Palette(hue, if (muted) 0.015 else 0.045)
        val t = Palette((hue + 60) % 360, if (muted) 0.025 else 0.07)
        val n = Palette(hue, if (gray) 0.0 else if (muted) 0.004 else 0.012)
        val nv = Palette(hue, if (gray) 0.006 else if (muted) 0.008 else 0.02)
        return if (dark) dark(p, s, t, n, nv) else light(p, s, t, n, nv)
    }

    private fun light(p: Palette, s: Palette, t: Palette, n: Palette, nv: Palette): Roles {
        val sem = semantic(false)
        return Roles(
            primary = p.tone(40.0), onPrimary = p.tone(100.0), primaryContainer = p.tone(90.0), onPrimaryContainer = p.tone(10.0),
            inversePrimary = p.tone(80.0),
            secondary = s.tone(40.0), onSecondary = s.tone(100.0), secondaryContainer = s.tone(90.0), onSecondaryContainer = s.tone(10.0),
            tertiary = t.tone(40.0), onTertiary = t.tone(100.0), tertiaryContainer = t.tone(90.0), onTertiaryContainer = t.tone(10.0),
            error = sem.error, onError = Tones.argb(255, 255, 255),
            errorContainer = solve(RED_HUE, 0.06, 90.0), onErrorContainer = solve(RED_HUE, 0.1, 10.0),
            background = n.tone(98.0), onBackground = n.tone(10.0),
            surface = n.tone(98.0), onSurface = n.tone(10.0),
            surfaceVariant = nv.tone(90.0), onSurfaceVariant = nv.tone(30.0),
            inverseSurface = n.tone(20.0), inverseOnSurface = n.tone(95.0),
            outline = nv.tone(50.0), outlineVariant = nv.tone(80.0),
            surfaceBright = n.tone(98.0), surfaceDim = n.tone(87.0),
            surfaceContainerLowest = n.tone(100.0), surfaceContainerLow = n.tone(96.0), surfaceContainer = n.tone(94.0),
            surfaceContainerHigh = n.tone(92.0), surfaceContainerHighest = n.tone(90.0),
            // 暗字（输入框的提示、右边的「›」、分隔线）：比 outline 再淡一点，对输入框的底色仍有 3:1。
            faint = nv.tone(55.0),
            sem = sem,
        )
    }

    private fun dark(p: Palette, s: Palette, t: Palette, n: Palette, nv: Palette): Roles {
        val sem = semantic(true)
        return Roles(
            primary = p.tone(80.0), onPrimary = p.tone(20.0), primaryContainer = p.tone(30.0), onPrimaryContainer = p.tone(90.0),
            inversePrimary = p.tone(40.0),
            secondary = s.tone(80.0), onSecondary = s.tone(20.0), secondaryContainer = s.tone(30.0), onSecondaryContainer = s.tone(90.0),
            tertiary = t.tone(80.0), onTertiary = t.tone(20.0), tertiaryContainer = t.tone(30.0), onTertiaryContainer = t.tone(90.0),
            error = sem.error, onError = solve(RED_HUE, 0.1, 20.0),
            errorContainer = solve(RED_HUE, 0.08, 30.0), onErrorContainer = solve(RED_HUE, 0.05, 90.0),
            background = n.tone(6.0), onBackground = n.tone(90.0),
            surface = n.tone(6.0), onSurface = n.tone(90.0),
            surfaceVariant = nv.tone(30.0), onSurfaceVariant = nv.tone(80.0),
            inverseSurface = n.tone(90.0), inverseOnSurface = n.tone(20.0),
            outline = nv.tone(60.0), outlineVariant = nv.tone(30.0),
            surfaceBright = n.tone(24.0), surfaceDim = n.tone(6.0),
            surfaceContainerLowest = n.tone(4.0), surfaceContainerLow = n.tone(10.0), surfaceContainer = n.tone(12.0),
            surfaceContainerHigh = n.tone(17.0), surfaceContainerHighest = n.tone(22.0),
            faint = nv.tone(50.0),
            sem = sem,
        )
    }

    private val semLight by lazy { makeSemantic(false) }
    private val semDark by lazy { makeSemantic(true) }

    /**
     * 有含义的颜色：只看明暗。浅色的字取色调 40～42（对浅色的底 4.5:1 以上），深色取 72～80；增删的底色浅色 90、深色 22，
     * 带一点自己的色相，上面的字（正文、增删的颜色）都在 4.5:1 以上。
     */
    fun semantic(dark: Boolean): Semantic = if (dark) semDark else semLight

    private fun makeSemantic(dark: Boolean): Semantic = if (dark) {
        Semantic(
            added = solve(GREEN_HUE, 0.14, 80.0),
            removed = solve(RED_HUE, 0.17, 72.0),
            addedBg = solve(GREEN_HUE, 0.04, 22.0),
            removedBg = solve(RED_HUE, 0.04, 22.0),
            error = solve(RED_HUE, 0.17, 72.0),
            warn = solve(AMBER_HUE, 0.12, 78.0),
            good = solve(GREEN_HUE, 0.14, 80.0),
        )
    } else {
        Semantic(
            added = solve(GREEN_HUE, 0.14, 40.0),
            removed = solve(RED_HUE, 0.17, 40.0),
            addedBg = solve(GREEN_HUE, 0.05, 90.0),
            removedBg = solve(RED_HUE, 0.05, 90.0),
            error = solve(RED_HUE, 0.17, 40.0),
            warn = solve(AMBER_HUE, 0.12, 42.0),
            good = solve(GREEN_HUE, 0.14, 40.0),
        )
    }

    /**
     * 壁纸给的几个颜色（`WallpaperColors` 的主、次、第三色，按占的面积排）里挑种子：第一个彩度够（≥ 0.04）的；都是灰的就用第一个。
     * Android 12 起系统挑颜色时偏向有彩度的（灰蒙蒙的天上一辆红车，选红），8.1～11 的主色只看面积；这样挑，两边更接近。
     */
    fun pickSeed(colors: List<Int>): Int? = colors.firstOrNull { Tones.oklch(it).c >= 0.04 } ?: colors.firstOrNull()

    /** 色相 [hue]（度）的强调色种子（自选强调色的滑条、预设）。 */
    fun accentSeed(hue: Double): Int = solve(((hue % 360) + 360) % 360, ACCENT_CHROMA, ACCENT_TONE)

    /** 种子的色相（度），给滑条定位。 */
    fun hueOf(seed: Int): Double = Tones.oklch(seed).h
}
