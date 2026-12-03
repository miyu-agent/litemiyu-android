package io.github.miyu_agent.litemiyu.ui.theme

/**
 * 一整套配色：Material 3 的各个角色，加上 LiteMiyu 自己要的几样（[faint] 暗字、增删的字和底色、警告、成功）。颜色是 ARGB 的 Int。
 * 由 [Schemes.fromSeed] 从一个颜色生成；界面那一层（Theme.kt）把它换成 Compose 的 ColorScheme 和 [LmColors]。
 */
data class Roles(
    val primary: Int,
    val onPrimary: Int,
    val primaryContainer: Int,
    val onPrimaryContainer: Int,
    val inversePrimary: Int,
    val secondary: Int,
    val onSecondary: Int,
    val secondaryContainer: Int,
    val onSecondaryContainer: Int,
    val tertiary: Int,
    val onTertiary: Int,
    val tertiaryContainer: Int,
    val onTertiaryContainer: Int,
    val error: Int,
    val onError: Int,
    val errorContainer: Int,
    val onErrorContainer: Int,
    val background: Int,
    val onBackground: Int,
    val surface: Int,
    val onSurface: Int,
    val surfaceVariant: Int,
    val onSurfaceVariant: Int,
    val inverseSurface: Int,
    val inverseOnSurface: Int,
    val outline: Int,
    val outlineVariant: Int,
    val surfaceBright: Int,
    val surfaceDim: Int,
    val surfaceContainerLowest: Int,
    val surfaceContainerLow: Int,
    val surfaceContainer: Int,
    val surfaceContainerHigh: Int,
    val surfaceContainerHighest: Int,
    val faint: Int,
    val sem: Semantic,
)

/** 有含义的颜色：增、删（字和底色）、错误、警告、成功。色相固定，不随强调色变（[Schemes.semantic]）。 */
data class Semantic(
    val added: Int,
    val removed: Int,
    val addedBg: Int,
    val removedBg: Int,
    val error: Int,
    val warn: Int,
    val good: Int,
)
