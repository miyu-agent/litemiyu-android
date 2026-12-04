package io.github.miyu_agent.litemiyu.ui.theme

/** 配色方案（设置 › 外观；docs/02 第十五节）。 */
enum class ColorSource {
    /** 壁纸的颜色：从壁纸的主色生成（Android 8.1 起，壁纸给得出颜色时）。 */
    WALLPAPER,

    /** 简洁：中性的灰阶加一个强调色（[SimpleAccent]）；壁纸给不出颜色时也用它。 */
    SIMPLE,
}

/** 明暗。 */
enum class DarkMode { SYSTEM, LIGHT, DARK }

/**
 * 「简洁」的强调色：几个预设，不自由取色。[id] 存进应用的偏好；[light]、[dark] 是浅色、深色下的颜色（ARGB），
 * 对底色、对按钮上的字的对比度由 SimpleTest 守着。蓝色是 Miyu 的蓝（miyu-web 默认主题的 `--accent`），是默认。
 */
enum class SimpleAccent(val id: String, val light: Int, val dark: Int) {
    BLUE("blue", 0xFF3A63C9.toInt(), 0xFF7AA2F7.toInt()),
    PURPLE("purple", 0xFF7C3AED.toInt(), 0xFFA78BFA.toInt()),
    TEAL("teal", 0xFF0F766E.toInt(), 0xFF2DD4BF.toInt()),
    ROSE("rose", 0xFFBE185D.toInt(), 0xFFF472B6.toInt()),
    ORANGE("orange", 0xFFC2410C.toInt(), 0xFFFB923C.toInt()),
    ;

    fun color(dark: Boolean): Int = if (dark) this.dark else light

    companion object {
        val DEFAULT = BLUE

        fun of(id: String?): SimpleAccent? = entries.firstOrNull { it.id == id }
    }
}

/**
 * 外观的偏好（应用自己的设置，不进核心的配置）加上现在壁纸的颜色。[accent] 是「简洁」的强调色；
 * [wallpaper] 是从壁纸挑出来的种子，读不到（Android 8.1 以前、动态壁纸不给颜色）是 null。
 */
data class Look(
    val source: ColorSource,
    val mode: DarkMode,
    val accent: SimpleAccent = SimpleAccent.DEFAULT,
    val wallpaper: Int? = null,
) {
    companion object {
        /** 能读壁纸颜色的版本（`WallpaperManager.getWallpaperColors` 从 API 27 起）。 */
        const val WALLPAPER_MIN_SDK = 27

        /** 默认：配色方案是壁纸的颜色（给不出时自动用「简洁」，[Looks.resolve]）；8.1 以前读不到壁纸，直接是「简洁」。明暗跟随系统。 */
        fun default(sdk: Int) = Look(
            source = if (sdk >= WALLPAPER_MIN_SDK) ColorSource.WALLPAPER else ColorSource.SIMPLE,
            mode = DarkMode.SYSTEM,
        )
    }
}

/** 最后用哪一套：「简洁」带它的强调色，或者从壁纸的种子生成的。 */
sealed interface PaletteChoice {
    data class Simple(val accent: SimpleAccent) : PaletteChoice
    data class Generated(val seed: Int) : PaletteChoice
}

object Looks {
    /**
     * 照偏好和系统版本 [sdk] 定用哪一套。「壁纸的颜色」用我们自己从壁纸的颜色算的那一套（同一张壁纸在 Android 8.1～16 上一样，
     * 不受有的系统 12 以上不给动态配色、或者给固定一套的影响）；壁纸给不出颜色时用「简洁」。
     */
    fun resolve(look: Look, sdk: Int): PaletteChoice =
        if (look.source == ColorSource.WALLPAPER && wallpaperReady(look, sdk)) {
            PaletteChoice.Generated(look.wallpaper!!)
        } else {
            PaletteChoice.Simple(look.accent)
        }

    /** 壁纸给得出颜色：版本够、读到了。给不出时外观页上「壁纸的颜色」不能选。 */
    fun wallpaperReady(look: Look, sdk: Int): Boolean = sdk >= Look.WALLPAPER_MIN_SDK && look.wallpaper != null

    /** 明暗：[systemDark] 是系统现在是不是深色。 */
    fun isDark(mode: DarkMode, systemDark: Boolean): Boolean = when (mode) {
        DarkMode.SYSTEM -> systemDark
        DarkMode.LIGHT -> false
        DarkMode.DARK -> true
    }

    /**
     * 抽屉「设置」那一行右边的按钮切到的明暗：切到和现在显示的（[dark]）相反的那一边；切完和手机这一刻的明暗（[systemDark]）一样的，
     * 回到「跟随系统」，不一样的才记成定的浅色、深色（项目主人 2026-12-04：「主题的明暗不是应该跟随手机吗」：点一下再点回来又是跟着
     * 手机走的，不留下一个不知道的固定值）。miyu-web `packages/theme` 的 `toggle` 只写定的那一边，不回跟随系统，这里不一样。
     */
    fun toggled(dark: Boolean, systemDark: Boolean): DarkMode = when {
        !dark == systemDark -> DarkMode.SYSTEM
        dark -> DarkMode.LIGHT
        else -> DarkMode.DARK
    }
}
