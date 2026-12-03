package io.github.miyu_agent.litemiyu.ui.theme

/**
 * 外观的偏好在应用设置里存的样子，和旧版本存的值怎么迁过来（不碰 Android，JVM 测试守着）。
 *
 * 旧版本（2026-12-03 起）的配色来源有三种：跟随壁纸 `WALLPAPER`、LiteMiyu 内置配色 `BUILTIN`（Tokyo Night）、自选强调色 `CUSTOM`
 * （存一个任意的颜色 `look_accent`），另有「用系统的动态配色」的开关。现在只剩「壁纸的颜色」和「简洁」两种、强调色只有几个预设：
 * - `BUILTIN` 迁到「简洁」，强调色用默认的蓝；
 * - `CUSTOM` 迁到「简洁」；以前选过自选的强调色的（不论现在用的哪种），强调色取色相最近的那个预设；
 * - `WALLPAPER` 照旧（读不到壁纸颜色的版本迁到「简洁」）；动态配色的开关不要了。
 * 读不懂的值一律当没存过，用默认的（[Look.default]）。迁过以后写回新的值、删掉旧的键，不留下界面上选不到的值。
 */
data class StoredLook(
    val source: String? = null,
    val mode: String? = null,
    val accent: String? = null,
    val legacyAccent: Int? = null,
    val wallpaper: Int? = null,
)

object LookPrefs {
    /** 存的值（新的、旧的都行）读成 [Look]。 */
    fun read(stored: StoredLook, sdk: Int): Look {
        val d = Look.default(sdk)
        val source = when (stored.source) {
            ColorSource.WALLPAPER.name -> if (sdk >= Look.WALLPAPER_MIN_SDK) ColorSource.WALLPAPER else ColorSource.SIMPLE
            ColorSource.SIMPLE.name, LEGACY_BUILTIN, LEGACY_CUSTOM -> ColorSource.SIMPLE
            else -> d.source
        }
        val accent = SimpleAccent.of(stored.accent)
            ?: stored.legacyAccent?.let(::nearest)
            ?: SimpleAccent.DEFAULT
        val mode = DarkMode.entries.firstOrNull { it.name == stored.mode } ?: d.mode
        return Look(source, mode, accent, stored.wallpaper)
    }

    /** 存的是不是旧版本的写法（要写回新的值、删掉旧的键）。 */
    fun isLegacy(stored: StoredLook): Boolean =
        stored.source == LEGACY_BUILTIN || stored.source == LEGACY_CUSTOM || stored.legacyAccent != null ||
            (stored.accent != null && SimpleAccent.of(stored.accent) == null)

    /** 色相（OKLCH）离 [color] 最近的预设（看浅色的那个）。几乎是灰的颜色看不出色相，用默认的。 */
    fun nearest(color: Int): SimpleAccent {
        val lch = Tones.oklch(color)
        if (lch.c < Schemes.GRAY_CHROMA) return SimpleAccent.DEFAULT
        return SimpleAccent.entries.minBy { Tones.hueDistance(Tones.oklch(it.light).h, lch.h) }
    }

    const val LEGACY_BUILTIN = "BUILTIN"
    const val LEGACY_CUSTOM = "CUSTOM"
}
