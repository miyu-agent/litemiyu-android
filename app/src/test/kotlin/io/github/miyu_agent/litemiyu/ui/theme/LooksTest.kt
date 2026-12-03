package io.github.miyu_agent.litemiyu.ui.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 外观的偏好最后用哪一套配色（[Looks.resolve]）、明暗（[Looks.isDark]）、默认值。 */
class LooksTest {
    private val seed = 0xFF3050C0.toInt()
    private val accent = 0xFFC05030.toInt()
    private fun look(source: ColorSource, wallpaper: Int? = seed, system: Boolean = false) =
        Look(source, DarkMode.SYSTEM, accent, system, wallpaper)

    @Test
    fun wallpaperUsesOurOwnSchemeOnEveryVersion() {
        // 同一张壁纸：8.1、11、12、16 上都是自己从壁纸颜色算的那一套。
        for (sdk in listOf(27, 30, 31, 33, 37)) {
            assertEquals("API $sdk", PaletteChoice.Generated(seed), Looks.resolve(look(ColorSource.WALLPAPER), sdk))
        }
    }

    @Test
    fun wallpaperWithoutColorsFallsBack() {
        assertEquals(PaletteChoice.SystemDynamic, Looks.resolve(look(ColorSource.WALLPAPER, wallpaper = null), 33))
        assertEquals(PaletteChoice.Builtin, Looks.resolve(look(ColorSource.WALLPAPER, wallpaper = null), 29))
        // 8.1 以前读不到壁纸颜色：哪怕留着以前的种子也用内置的。
        assertEquals(PaletteChoice.Builtin, Looks.resolve(look(ColorSource.WALLPAPER), 26))
    }

    @Test
    fun systemColorsOnlyFrom12() {
        assertEquals(PaletteChoice.SystemDynamic, Looks.resolve(look(ColorSource.WALLPAPER, system = true), 31))
        // 11 以下没有系统的动态配色：开关不起作用，照旧自己算。
        assertEquals(PaletteChoice.Generated(seed), Looks.resolve(look(ColorSource.WALLPAPER, system = true), 30))
    }

    @Test
    fun builtinAndCustom() {
        for (sdk in listOf(24, 30, 37)) {
            assertEquals(PaletteChoice.Builtin, Looks.resolve(look(ColorSource.BUILTIN), sdk))
            assertEquals(PaletteChoice.Generated(accent), Looks.resolve(look(ColorSource.CUSTOM), sdk))
        }
    }

    @Test
    fun darkMode() {
        assertTrue(Looks.isDark(DarkMode.SYSTEM, true))
        assertFalse(Looks.isDark(DarkMode.SYSTEM, false))
        assertFalse(Looks.isDark(DarkMode.LIGHT, true))
        assertTrue(Looks.isDark(DarkMode.DARK, false))
    }

    @Test
    fun defaults() {
        assertEquals(ColorSource.WALLPAPER, Look.default(27).source)
        assertEquals(ColorSource.BUILTIN, Look.default(26).source)
        assertEquals(DarkMode.SYSTEM, Look.default(37).mode)
        // 自选强调色的默认是第一个预设（淡紫，和内置配色的强调色同一个色相）。
        assertTrue(Tones.hueDistance(Schemes.hueOf(Look.DEFAULT_ACCENT), Tones.oklch(0xFFBB9AF7.toInt()).h) < 3)
    }
}
