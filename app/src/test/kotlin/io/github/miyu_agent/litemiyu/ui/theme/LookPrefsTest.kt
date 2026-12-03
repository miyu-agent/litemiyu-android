package io.github.miyu_agent.litemiyu.ui.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 存的外观偏好怎么读、旧版本（内置配色、自选强调色、动态配色）的值怎么迁（[LookPrefs]）。 */
class LookPrefsTest {
    private fun read(s: StoredLook, sdk: Int = 33) = LookPrefs.read(s, sdk)

    @Test
    fun nothingStoredIsTheDefault() {
        assertEquals(Look.default(33), read(StoredLook()))
        assertEquals(Look.default(24), read(StoredLook(), 24))
        assertFalse(LookPrefs.isLegacy(StoredLook()))
    }

    @Test
    fun newValuesReadBack() {
        val s = StoredLook(source = "SIMPLE", mode = "DARK", accent = "rose", wallpaper = 0xFF112233.toInt())
        assertEquals(Look(ColorSource.SIMPLE, DarkMode.DARK, SimpleAccent.ROSE, 0xFF112233.toInt()), read(s))
        assertFalse(LookPrefs.isLegacy(s))
        assertEquals(ColorSource.WALLPAPER, read(StoredLook(source = "WALLPAPER")).source)
    }

    @Test
    fun oldBuiltinBecomesSimpleBlue() {
        val s = StoredLook(source = "BUILTIN", mode = "LIGHT")
        val look = read(s)
        assertEquals(ColorSource.SIMPLE, look.source)
        assertEquals(SimpleAccent.BLUE, look.accent)
        assertEquals(DarkMode.LIGHT, look.mode)
        assertTrue(LookPrefs.isLegacy(s))
    }

    @Test
    fun oldCustomAccentBecomesTheNearestPreset() {
        // 旧的自选强调色（种子）：淡紫 → 紫，玫红 → 玫红，珊瑚 → 橙，青绿 → 青。
        val cases = mapOf(
            0xFFBB9AF7.toInt() to SimpleAccent.PURPLE,
            0xFFD02060.toInt() to SimpleAccent.ROSE,
            0xFFE07040.toInt() to SimpleAccent.ORANGE,
            0xFF20A0A0.toInt() to SimpleAccent.TEAL,
            0xFF3050C0.toInt() to SimpleAccent.BLUE,
        )
        for ((seed, want) in cases) {
            val s = StoredLook(source = "CUSTOM", legacyAccent = seed)
            assertEquals("%08X".format(seed), Look(ColorSource.SIMPLE, DarkMode.SYSTEM, want), read(s))
            assertTrue(LookPrefs.isLegacy(s))
        }
        // 选过自选的颜色、后来换回跟随壁纸的：配色方案照旧，强调色记着最近的那个（以后换「简洁」时用）。
        val back = read(StoredLook(source = "WALLPAPER", legacyAccent = 0xFFD02060.toInt()))
        assertEquals(ColorSource.WALLPAPER, back.source)
        assertEquals(SimpleAccent.ROSE, back.accent)
        // 几乎是灰的种子看不出色相：用默认的蓝。
        assertEquals(SimpleAccent.BLUE, read(StoredLook(source = "CUSTOM", legacyAccent = 0xFF808080.toInt())).accent)
    }

    @Test
    fun garbageNeverLeavesAnUnselectableValue() {
        // 读不懂的值当没存过：配色方案、强调色、明暗都落在界面上选得到的值里，并且要写回。
        val s = StoredLook(source = "RAINBOW", mode = "DIM", accent = "gold")
        val look = read(s)
        assertEquals(Look.default(33).source, look.source)
        assertEquals(DarkMode.SYSTEM, look.mode)
        assertEquals(SimpleAccent.BLUE, look.accent)
        assertTrue(LookPrefs.isLegacy(s))
        for (sdk in listOf(24, 26, 27, 30, 33)) {
            for (source in listOf(null, "WALLPAPER", "BUILTIN", "CUSTOM", "SIMPLE", "x")) {
                val l = read(StoredLook(source = source, legacyAccent = 0xFFBB9AF7.toInt()), sdk)
                assertTrue("$sdk $source", l.source in ColorSource.entries && l.accent in SimpleAccent.entries)
                // 8.1 以前「壁纸的颜色」选不到：不会留在它上面。
                if (sdk < Look.WALLPAPER_MIN_SDK) assertEquals(ColorSource.SIMPLE, l.source)
            }
        }
    }
}
