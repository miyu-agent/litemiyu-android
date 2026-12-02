package io.github.miyu_agent.litemiyu.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily

/** 等宽字体：命令、代码、路径、脚注里的数字。 */
val Mono = FontFamily.Monospace

/**
 * 明暗跟随系统；Android 12 以上跟随系统的动态配色，以下用内置的一套（docs/02 第四节）。
 * [dynamic] 给 false 时总用内置的（截图对照终端的配色时用）。
 */
@Composable
fun LiteMiyuTheme(dynamic: Boolean = true, content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val context = LocalContext.current
    val useDynamic = dynamic && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val scheme = when {
        useDynamic && dark -> dynamicDarkColorScheme(context)
        useDynamic -> dynamicLightColorScheme(context)
        else -> builtinScheme(dark)
    }
    val lm = if (useDynamic) Builtin.fromScheme(scheme, dark) else if (dark) Builtin.dark else Builtin.light
    MaterialTheme(colorScheme = scheme) {
        CompositionLocalProvider(LocalLm provides lm, content = content)
    }
}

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
