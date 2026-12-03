package io.github.miyu_agent.litemiyu.ui.theme

import android.content.Context
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily

/** 等宽字体：命令、代码、路径、脚注里的数字。 */
val Mono = FontFamily.Monospace

/** 现在是不是深色（外观的明暗可以和系统不一样，页面要知道的照这个，不照 isSystemInDarkTheme）。 */
val LocalDark = staticCompositionLocalOf { false }

/**
 * 应用的配色（docs/02 第七节第 8 条）：照外观的偏好 [look]（配色来源、明暗、自选的强调色、壁纸的颜色）定用哪一套
 * （[Looks.resolve]），明暗照 [Looks.isDark]。默认的 [look] 是「跟随壁纸、明暗跟随系统」但没有壁纸的颜色（debug 的面板页用）。
 */
@Composable
fun LiteMiyuTheme(look: Look = Look.default(Build.VERSION.SDK_INT), content: @Composable () -> Unit) {
    val dark = Looks.isDark(look.mode, isSystemInDarkTheme())
    val choice = Looks.resolve(look, Build.VERSION.SDK_INT)
    val context = LocalContext.current
    // 系统的动态配色在壁纸换了时随配置变：以配置做键之一。
    val config = if (choice == PaletteChoice.SystemDynamic) LocalConfiguration.current else null
    val colors = remember(choice, dark, config) { themeColors(choice, dark, context) }
    MaterialTheme(colorScheme = colors.scheme) {
        CompositionLocalProvider(LocalLm provides colors.lm, LocalDark provides dark, content = content)
    }
}

/** 一套配色在 Compose 里的样子：Material 的 [scheme] 和 LiteMiyu 自己的 [lm]。 */
class ThemeColors(val scheme: ColorScheme, val lm: LmColors)

/** [choice] 在 [dark] 明暗下的配色。动态配色要 Android 12 起（[Looks.resolve] 只在 12 起交 SystemDynamic）。 */
fun themeColors(choice: PaletteChoice, dark: Boolean, context: Context): ThemeColors = when (choice) {
    PaletteChoice.Builtin -> ThemeColors(builtinScheme(dark), if (dark) Builtin.dark else Builtin.light)
    PaletteChoice.SystemDynamic -> {
        val scheme = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        } else {
            builtinScheme(dark)
        }
        ThemeColors(scheme, Builtin.fromScheme(scheme, dark))
    }
    is PaletteChoice.Generated -> Schemes.fromSeed(choice.seed, dark).let { ThemeColors(it.toScheme(dark), it.toLm()) }
}

private fun c(argb: Int) = Color(argb)

/** 生成的一套换成 Compose 的 ColorScheme。 */
fun Roles.toScheme(dark: Boolean): ColorScheme = if (dark) {
    darkColorScheme(
        primary = c(primary),
        onPrimary = c(onPrimary),
        primaryContainer = c(primaryContainer),
        onPrimaryContainer = c(onPrimaryContainer),
        inversePrimary = c(inversePrimary),
        secondary = c(secondary),
        onSecondary = c(onSecondary),
        secondaryContainer = c(secondaryContainer),
        onSecondaryContainer = c(onSecondaryContainer),
        tertiary = c(tertiary),
        onTertiary = c(onTertiary),
        tertiaryContainer = c(tertiaryContainer),
        onTertiaryContainer = c(onTertiaryContainer),
        background = c(background),
        onBackground = c(onBackground),
        surface = c(surface),
        onSurface = c(onSurface),
        surfaceVariant = c(surfaceVariant),
        onSurfaceVariant = c(onSurfaceVariant),
        inverseSurface = c(inverseSurface),
        inverseOnSurface = c(inverseOnSurface),
        error = c(error),
        onError = c(onError),
        errorContainer = c(errorContainer),
        onErrorContainer = c(onErrorContainer),
        outline = c(outline),
        outlineVariant = c(outlineVariant),
        surfaceBright = c(surfaceBright),
        surfaceContainer = c(surfaceContainer),
        surfaceContainerHigh = c(surfaceContainerHigh),
        surfaceContainerHighest = c(surfaceContainerHighest),
        surfaceContainerLow = c(surfaceContainerLow),
        surfaceContainerLowest = c(surfaceContainerLowest),
        surfaceDim = c(surfaceDim),
        surfaceTint = c(primary),
    )
} else {
    lightColorScheme(
        primary = c(primary),
        onPrimary = c(onPrimary),
        primaryContainer = c(primaryContainer),
        onPrimaryContainer = c(onPrimaryContainer),
        inversePrimary = c(inversePrimary),
        secondary = c(secondary),
        onSecondary = c(onSecondary),
        secondaryContainer = c(secondaryContainer),
        onSecondaryContainer = c(onSecondaryContainer),
        tertiary = c(tertiary),
        onTertiary = c(onTertiary),
        tertiaryContainer = c(tertiaryContainer),
        onTertiaryContainer = c(onTertiaryContainer),
        background = c(background),
        onBackground = c(onBackground),
        surface = c(surface),
        onSurface = c(onSurface),
        surfaceVariant = c(surfaceVariant),
        onSurfaceVariant = c(onSurfaceVariant),
        inverseSurface = c(inverseSurface),
        inverseOnSurface = c(inverseOnSurface),
        error = c(error),
        onError = c(onError),
        errorContainer = c(errorContainer),
        onErrorContainer = c(onErrorContainer),
        outline = c(outline),
        outlineVariant = c(outlineVariant),
        surfaceBright = c(surfaceBright),
        surfaceContainer = c(surfaceContainer),
        surfaceContainerHigh = c(surfaceContainerHigh),
        surfaceContainerHighest = c(surfaceContainerHighest),
        surfaceContainerLow = c(surfaceContainerLow),
        surfaceContainerLowest = c(surfaceContainerLowest),
        surfaceDim = c(surfaceDim),
        surfaceTint = c(primary),
    )
}

/** 生成的一套里 LiteMiyu 自己要的那几样。 */
fun Roles.toLm(): LmColors = LmColors(
    accent = c(primary),
    text = c(onSurface),
    dim = c(onSurfaceVariant),
    faint = c(faint),
    panel = c(surfaceContainer),
    added = c(sem.added),
    removed = c(sem.removed),
    addedBg = c(sem.addedBg),
    removedBg = c(sem.removedBg),
    error = c(sem.error),
    warn = c(sem.warn),
    good = c(sem.good),
    code = c(tertiary),
    link = c(primary),
    heading = c(primary),
    tableHead = c(primary),
)

private fun builtinScheme(dark: Boolean) = if (dark) {
    val c = Builtin.dark
    darkColorScheme(
        primary = c.accent,
        onPrimary = Builtin.darkBackground,
        secondary = c.link,
        tertiary = c.code,
        background = Builtin.darkBackground,
        onBackground = c.text,
        surface = Builtin.darkBackground,
        onSurface = c.text,
        surfaceVariant = c.panel,
        onSurfaceVariant = c.dim,
        surfaceContainerLowest = Builtin.darkBackground,
        surfaceContainerLow = c.panel,
        surfaceContainer = c.panel,
        surfaceContainerHigh = c.panel,
        surfaceContainerHighest = c.panel,
        outline = c.faint,
        outlineVariant = c.faint,
        error = c.error,
        secondaryContainer = c.panel,
        onSecondaryContainer = c.text,
    )
} else {
    val c = Builtin.light
    lightColorScheme(
        primary = c.accent,
        onPrimary = Builtin.lightBackground,
        secondary = c.link,
        tertiary = c.code,
        background = Builtin.lightBackground,
        onBackground = c.text,
        surface = Builtin.lightBackground,
        onSurface = c.text,
        surfaceVariant = c.panel,
        onSurfaceVariant = c.dim,
        surfaceContainerLowest = Builtin.lightBackground,
        surfaceContainerLow = c.panel,
        surfaceContainer = c.panel,
        surfaceContainerHigh = c.panel,
        surfaceContainerHighest = c.panel,
        outline = c.faint,
        outlineVariant = c.faint,
        error = c.error,
        secondaryContainer = c.panel,
        onSecondaryContainer = c.text,
    )
}
