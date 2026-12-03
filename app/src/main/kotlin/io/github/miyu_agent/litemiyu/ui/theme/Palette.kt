package io.github.miyu_agent.litemiyu.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/**
 * Material 的配色里没有的那几样：增删的颜色和底色、错误、警告、成功、暗色的字、代码和链接的颜色。
 * 内置配色（[Builtin]）的增、删、错误、警告、成功照终端 lm2-ui `theme/builtin.rs` 的 Tokyo Night 两套（NIGHT、DAY）；
 * 别的配色用 [Schemes.semantic]（同样的色相，色调照明暗取）。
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
)

val LocalLm = staticCompositionLocalOf { Builtin.dark }

/** 内置的两套（外观里选「LiteMiyu 内置配色」，或者读不到壁纸颜色的 Android 8.1～11）：深色底 #1a1b26、浅色底 #e1e2e7，强调色是终端截图里的淡紫。 */
object Builtin {
    val darkBackground = Color(0xFF1A1B26)
    val lightBackground = Color(0xFFE1E2E7)

    val dark = LmColors(
        accent = Color(0xFFBB9AF7),
        text = Color(0xFFC0CAF5),
        dim = Color(0xFF828BB8),
        faint = Color(0xFF565F89),
        panel = Color(0xFF24283B),
        added = Color(0xFF9ECE6A),
        removed = Color(0xFFF7768E),
        addedBg = Color(0xFF20303B),
        removedBg = Color(0xFF37222C),
        error = Color(0xFFF7768E),
        warn = Color(0xFFE0AF68),
        good = Color(0xFF9ECE6A),
        code = Color(0xFF7DCFFF),
        link = Color(0xFF7AA2F7),
        heading = Color(0xFFBB9AF7),
        tableHead = Color(0xFF7AA2F7),
    )

    val light = LmColors(
        accent = Color(0xFF9854F1),
        text = Color(0xFF3760BF),
        dim = Color(0xFF68709A),
        faint = Color(0xFFA1A6C5),
        panel = Color(0xFFD0D5E3),
        added = Color(0xFF587539),
        removed = Color(0xFFF52A65),
        addedBg = Color(0xFFD4E5DF),
        removedBg = Color(0xFFF0D3D8),
        error = Color(0xFFF52A65),
        warn = Color(0xFF8C6C3E),
        good = Color(0xFF587539),
        code = Color(0xFF188092),
        link = Color(0xFF2E7DE9),
        heading = Color(0xFF9854F1),
        tableHead = Color(0xFF2E7DE9),
    )

    /**
     * 系统的动态配色时：字、暗字、强调色从系统的配色来；增删、错误、警告、成功用生成配色里那几样（色相固定，[Schemes.semantic]），
     * 和「跟随壁纸」自己算的那一套一致。
     */
    fun fromScheme(scheme: ColorScheme, dark: Boolean): LmColors {
        val sem = Schemes.semantic(dark)
        return LmColors(
            accent = scheme.primary,
            text = scheme.onSurface,
            dim = scheme.onSurfaceVariant,
            faint = scheme.outline,
            panel = scheme.surfaceContainer,
            added = Color(sem.added),
            removed = Color(sem.removed),
            addedBg = Color(sem.addedBg),
            removedBg = Color(sem.removedBg),
            error = Color(sem.error),
            warn = Color(sem.warn),
            good = Color(sem.good),
            code = scheme.tertiary,
            link = scheme.primary,
            heading = scheme.primary,
            tableHead = scheme.primary,
        )
    }
}
