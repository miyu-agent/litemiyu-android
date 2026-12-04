package io.github.miyu_agent.litemiyu.ui.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 外观的偏好最后用哪一套配色（[Looks.resolve]）、明暗（[Looks.isDark]）、默认值。 */
class LooksTest {
    private val seed = 0xFF3050C0.toInt()
    private fun look(source: ColorSource, wallpaper: Int? = seed, accent: SimpleAccent = SimpleAccent.TEAL) =
        Look(source, DarkMode.SYSTEM, accent, wallpaper)

    @Test
    fun wallpaperUsesOurOwnSchemeOnEveryVersion() {
        // 给得出壁纸颜色时：8.1、11、12、16 上都是自己从壁纸颜色算的那一套。
        for (sdk in listOf(27, 30, 31, 33, 37)) {
            assertEquals("API $sdk", PaletteChoice.Generated(seed), Looks.resolve(look(ColorSource.WALLPAPER), sdk))
            assertTrue(Looks.wallpaperReady(look(ColorSource.WALLPAPER), sdk))
        }
    }

    @Test
    fun wallpaperWithoutColorsFallsBackToSimple() {
        // 给不出壁纸颜色（动态壁纸不给、还没读到）：12 以上、以下都用「简洁」，带人选的强调色；不再退到系统的动态配色。
        for (sdk in listOf(29, 31, 33)) {
            assertEquals(PaletteChoice.Simple(SimpleAccent.TEAL), Looks.resolve(look(ColorSource.WALLPAPER, wallpaper = null), sdk))
            assertFalse(Looks.wallpaperReady(look(ColorSource.WALLPAPER, wallpaper = null), sdk))
        }
        // 8.1 以前读不到壁纸颜色：哪怕留着以前的种子也用「简洁」。
        assertEquals(PaletteChoice.Simple(SimpleAccent.TEAL), Looks.resolve(look(ColorSource.WALLPAPER), 26))
        assertFalse(Looks.wallpaperReady(look(ColorSource.WALLPAPER), 26))
    }

    @Test
    fun simpleIgnoresTheWallpaper() {
        for (sdk in listOf(24, 30, 37)) {
            assertEquals(PaletteChoice.Simple(SimpleAccent.TEAL), Looks.resolve(look(ColorSource.SIMPLE), sdk))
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
        assertEquals(ColorSource.SIMPLE, Look.default(26).source)
        assertEquals(DarkMode.SYSTEM, Look.default(37).mode)
        // 「简洁」的默认强调色是 Miyu 的蓝（miyu-web 默认主题的 --accent）。
        assertEquals(SimpleAccent.BLUE, Look.default(33).accent)
        assertEquals(0xFF3A63C9.toInt(), SimpleAccent.BLUE.light)
        assertEquals(0xFF7AA2F7.toInt(), SimpleAccent.BLUE.dark)
        // 第一次打开、还没读到壁纸颜色：是「简洁」。
        assertEquals(PaletteChoice.Simple(SimpleAccent.BLUE), Looks.resolve(Look.default(33), 33))
    }

    @Test
    fun theDrawerButtonFlipsAndComesBackToFollowingThePhone() {
        // 手机浅色、跟随系统：点一下 → 定的深色
        var mode = DarkMode.SYSTEM
        var phoneDark = false
        mode = Looks.toggled(Looks.isDark(mode, phoneDark), phoneDark)
        assertEquals(DarkMode.DARK, mode)
        assertTrue(Looks.isDark(mode, phoneDark))
        // 再点一下 → 回到跟随系统（浅色）
        mode = Looks.toggled(Looks.isDark(mode, phoneDark), phoneDark)
        assertEquals(DarkMode.SYSTEM, mode)
        assertFalse(Looks.isDark(mode, phoneDark))
        // 手机这时切成深色 → 应用跟着变深
        phoneDark = true
        assertTrue(Looks.isDark(mode, phoneDark))
        // 手机深色、偏好是定的浅色：点一下 → 跟随系统（深色）
        mode = DarkMode.LIGHT
        mode = Looks.toggled(Looks.isDark(mode, phoneDark), phoneDark)
        assertEquals(DarkMode.SYSTEM, mode)
        assertTrue(Looks.isDark(mode, phoneDark))
        // 手机深色、跟随系统：点一下 → 定的浅色
        assertEquals(DarkMode.LIGHT, Looks.toggled(dark = true, systemDark = true))
    }
}
