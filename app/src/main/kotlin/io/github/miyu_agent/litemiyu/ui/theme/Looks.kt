package io.github.miyu_agent.litemiyu.ui.theme

/** 配色来源（设置 › 外观；docs/02 第七节第 8 条）。 */
enum class ColorSource {
    /** 跟随壁纸：从壁纸的主色生成（Android 8.1 起）。 */
    WALLPAPER,

    /** LiteMiyu 内置的那一套（终端的 Tokyo Night：深色底 #1a1b26、淡紫的强调色）。 */
    BUILTIN,

    /** 自选强调色：从选的颜色生成。 */
    CUSTOM,
}

/** 明暗。 */
enum class DarkMode { SYSTEM, LIGHT, DARK }

/**
 * 外观的偏好（应用自己的设置，不进核心的配置）加上现在壁纸的颜色。
 * [accent] 是自选的强调色（种子）；[systemColors] 为真时「跟随壁纸」在 Android 12 起改用系统的动态配色（和系统里别的应用一致）；
 * [wallpaper] 是从壁纸挑出来的种子，读不到（Android 8.1 以前、动态壁纸不给颜色）是 null。
 */
data class Look(
    val source: ColorSource,
    val mode: DarkMode,
    val accent: Int,
    val systemColors: Boolean = false,
    val wallpaper: Int? = null,
) {
    companion object {
        /** 自选强调色的默认：预设的第一个（淡紫）。 */
        val DEFAULT_ACCENT = Schemes.accentSeed(Schemes.PRESET_HUES[0])

        /** 能读壁纸颜色的版本（`WallpaperManager.getWallpaperColors` 从 API 27 起）。 */
        const val WALLPAPER_MIN_SDK = 27

        /** 系统的动态配色从 API 31 起。 */
        const val DYNAMIC_MIN_SDK = 31

        /** 默认：读得到壁纸颜色的版本跟随壁纸，读不到的用内置配色；明暗跟随系统。 */
        fun default(sdk: Int) = Look(
            source = if (sdk >= WALLPAPER_MIN_SDK) ColorSource.WALLPAPER else ColorSource.BUILTIN,
            mode = DarkMode.SYSTEM,
            accent = DEFAULT_ACCENT,
        )
    }
}

/** 最后用哪一套：内置的、系统的动态配色、从某个种子生成的。 */
sealed interface PaletteChoice {
    data object Builtin : PaletteChoice
    data object SystemDynamic : PaletteChoice
    data class Generated(val seed: Int) : PaletteChoice
}

object Looks {
    /**
     * 照偏好和系统版本 [sdk] 定用哪一套。
     *
     * 「跟随壁纸」优先用我们自己从壁纸的颜色算的那一套：同一张壁纸在 Android 8.1～16 上出来一样；有的国产系统 12 以上不给动态
     * 配色、或者给的是固定的一套，界面上分辨不出来，自己算就不受影响。读不到壁纸的颜色时，12 以上退到系统的动态配色，以下退到内置。
     * 人在「外观」里打开了「用系统的动态配色」（[Look.systemColors]，只在 12 以上有）时用系统的，和系统里别的应用一致。
     */
    fun resolve(look: Look, sdk: Int): PaletteChoice = when (look.source) {
        ColorSource.BUILTIN -> PaletteChoice.Builtin
        ColorSource.CUSTOM -> PaletteChoice.Generated(look.accent)
        ColorSource.WALLPAPER -> when {
            sdk >= Look.DYNAMIC_MIN_SDK && look.systemColors -> PaletteChoice.SystemDynamic
            look.wallpaper != null && sdk >= Look.WALLPAPER_MIN_SDK -> PaletteChoice.Generated(look.wallpaper)
            sdk >= Look.DYNAMIC_MIN_SDK -> PaletteChoice.SystemDynamic
            else -> PaletteChoice.Builtin
        }
    }

    /** 明暗：[systemDark] 是系统现在是不是深色。 */
    fun isDark(mode: DarkMode, systemDark: Boolean): Boolean = when (mode) {
        DarkMode.SYSTEM -> systemDark
        DarkMode.LIGHT -> false
        DarkMode.DARK -> true
    }
}
