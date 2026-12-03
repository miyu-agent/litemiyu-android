package io.github.miyu_agent.litemiyu.ui.theme

import io.github.miyu_agent.litemiyu.ui.theme.Tones.contrast
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 从种子生成的配色（[Schemes]）：几种典型的壁纸主色（很亮的黄、很暗的蓝、灰、纯红……）出来的配色都能用——各个角色之间的对比度
 * 够，有含义的颜色不随强调色跑，主色的色相跟着种子。
 */
class SchemesTest {
    /** 典型的种子：很亮的黄、很暗的蓝、中灰、纯红、内置的淡紫、绿、近白、近黑、带一点暖色的灰（照片里常见的）。 */
    private val seeds = mapOf(
        "亮黄" to 0xFFFFEB3B.toInt(),
        "暗蓝" to 0xFF0D1B4A.toInt(),
        "灰" to 0xFF808080.toInt(),
        "纯红" to 0xFFFF0000.toInt(),
        "淡紫" to 0xFFBB9AF7.toInt(),
        "绿" to 0xFF4CAF50.toInt(),
        "近白" to 0xFFF5F5F0.toInt(),
        "近黑" to 0xFF050608.toInt(),
        "暖灰" to 0xFF8A7F74.toInt(),
        "青" to 0xFF00BCD4.toInt(),
    )

    private fun each(check: (name: String, dark: Boolean, r: Roles) -> Unit) {
        for ((name, seed) in seeds) for (dark in listOf(false, true)) check(name, dark, Schemes.fromSeed(seed, dark))
    }

    private fun need(what: String, fg: Int, bg: Int, min: Double) {
        val cr = contrast(fg, bg)
        assertTrue("$what 对比度 %.2f 不到 %.1f".format(cr, min), cr >= min)
    }

    @Test
    fun bodyTextOnEverySurfaceIsReadable() = each { name, dark, r ->
        val tag = "$name ${if (dark) "深" else "浅"}"
        val surfaces = mapOf(
            "surface" to r.surface, "background" to r.background, "containerLowest" to r.surfaceContainerLowest,
            "containerLow" to r.surfaceContainerLow, "container" to r.surfaceContainer, "containerHigh" to r.surfaceContainerHigh,
            "containerHighest" to r.surfaceContainerHighest,
        )
        for ((s, bg) in surfaces) {
            need("$tag 正文/$s", r.onSurface, bg, 4.5)
            need("$tag 暗字/$s", r.onSurfaceVariant, bg, 4.5)
        }
        need("$tag onBackground", r.onBackground, r.background, 4.5)
    }

    @Test
    fun onColorsAreReadableOnTheirContainers() = each { name, dark, r ->
        val tag = "$name ${if (dark) "深" else "浅"}"
        need("$tag onPrimary", r.onPrimary, r.primary, 4.5)
        need("$tag onPrimaryContainer", r.onPrimaryContainer, r.primaryContainer, 4.5)
        need("$tag onSecondary", r.onSecondary, r.secondary, 4.5)
        // 用户的话的气泡。
        need("$tag onSecondaryContainer", r.onSecondaryContainer, r.secondaryContainer, 4.5)
        need("$tag onTertiary", r.onTertiary, r.tertiary, 4.5)
        need("$tag onTertiaryContainer", r.onTertiaryContainer, r.tertiaryContainer, 4.5)
        need("$tag onError", r.onError, r.error, 4.5)
        need("$tag onErrorContainer", r.onErrorContainer, r.errorContainer, 4.5)
        need("$tag inverse", r.inverseOnSurface, r.inverseSurface, 4.5)
    }

    @Test
    fun accentAndCodeAreReadableAsText() = each { name, dark, r ->
        val tag = "$name ${if (dark) "深" else "浅"}"
        // 强调色当字用（分组的小标题、链接）；第三色是行内代码的字，底是 panel（surfaceContainer）。
        need("$tag 强调色/底", r.primary, r.surface, 4.5)
        need("$tag 链接/容器", r.primary, r.surfaceContainerHigh, 3.0)
        need("$tag 代码/panel", r.tertiary, r.surfaceContainer, 4.5)
        // 暗字（输入框的提示、「›」）：对输入框的底色（containerHigh）至少 3:1。
        need("$tag 暗字/输入框", r.faint, r.surfaceContainerHigh, 3.0)
        need("$tag 暗字/底", r.faint, r.surface, 3.0)
        // 发送键：强调色的圆对底色看得出来。
        need("$tag 发送键/底", r.primary, r.surface, 3.0)
    }

    @Test
    fun meaningfulColorsAreReadable() = each { name, dark, r ->
        val tag = "$name ${if (dark) "深" else "浅"}"
        val s = r.sem
        for ((what, fg) in listOf("错误" to s.error, "警告" to s.warn, "成功" to s.good, "增" to s.added, "删" to s.removed)) {
            need("$tag $what/底", fg, r.surface, 4.5)
            need("$tag $what/步骤容器", fg, r.surfaceContainerHigh, 4.5)
            need("$tag $what/panel", fg, r.surfaceContainer, 4.5)
        }
        // 差异：增删的行（底色）上面的字。
        need("$tag 增/增的底", s.added, s.addedBg, 4.5)
        need("$tag 删/删的底", s.removed, s.removedBg, 4.5)
        need("$tag 正文/增的底", r.onSurface, s.addedBg, 4.5)
        need("$tag 正文/删的底", r.onSurface, s.removedBg, 4.5)
    }

    @Test
    fun meaningfulColorsDoNotFollowTheAccent() {
        for (dark in listOf(false, true)) {
            val all = seeds.values.map { Schemes.fromSeed(it, dark).sem }.distinct()
            assertEquals("有含义的颜色不随种子变（${if (dark) "深" else "浅"}）", 1, all.size)
            val s = all.single()
            // 色相照固定的绿、红、琥珀（降彩度不改色相，只有 8 位的舍入）。
            assertHue("增", s.added, Schemes.GREEN_HUE)
            assertHue("成功", s.good, Schemes.GREEN_HUE)
            assertHue("删", s.removed, Schemes.RED_HUE)
            assertHue("错误", s.error, Schemes.RED_HUE)
            assertHue("警告", s.warn, Schemes.AMBER_HUE)
            // 删（红）和警告（琥珀）、增（绿）彼此分得开。
            assertTrue(Tones.hueDistance(Tones.oklch(s.removed).h, Tones.oklch(s.warn).h) > 40)
            assertTrue(Tones.hueDistance(Tones.oklch(s.added).h, Tones.oklch(s.warn).h) > 40)
        }
    }

    private fun assertHue(what: String, color: Int, hue: Double) {
        val h = Tones.oklch(color).h
        assertTrue("$what 的色相 %.1f，应在 %.0f 附近".format(h, hue), Tones.hueDistance(h, hue) < 4)
    }

    @Test
    fun primaryFollowsTheSeedHueAndTones() {
        for ((name, seed) in seeds) {
            val lch = Tones.oklch(seed)
            for (dark in listOf(false, true)) {
                val r = Schemes.fromSeed(seed, dark)
                assertEquals("$name 主色的色调", if (dark) 80.0 else 40.0, Tones.tone(r.primary), 0.6)
                assertEquals("$name 底色的色调", if (dark) 6.0 else 98.0, Tones.tone(r.surface), 0.6)
                assertEquals("$name 正文的色调", if (dark) 90.0 else 10.0, Tones.tone(r.onSurface), 0.6)
                if (lch.c >= Schemes.MUTED_CHROMA) {
                    val h = Tones.oklch(r.primary).h
                    assertTrue("$name 主色的色相 %.1f，种子 %.1f".format(h, lch.h), Tones.hueDistance(h, lch.h) < 6)
                    // 有颜色的种子，主色要看得出颜色。
                    assertTrue("$name 主色太灰", Tones.oklch(r.primary).c > 0.05)
                }
            }
        }
    }

    @Test
    fun grayWallpaperGivesAQuietScheme() {
        for (dark in listOf(false, true)) {
            val r = Schemes.fromSeed(0xFF808080.toInt(), dark)
            assertTrue("灰的种子：主色几乎是灰的", Tones.oklch(r.primary).c < 0.05)
            assertTrue("灰的种子：底色是灰的", Tones.oklch(r.surface).c < 0.005)
        }
    }

    @Test
    fun allColorsAreOpaque() = each { name, _, r ->
        val ints = listOf(r.primary, r.surface, r.onSurface, r.faint, r.sem.addedBg, r.surfaceContainerHigh)
        for (v in ints) assertEquals("$name 不透明", 0xFF, (v ushr 24) and 0xFF)
    }

    @Test
    fun sameSeedSameScheme() {
        // 纯计算：同一个种子算两遍一样（各个 Android 版本上一致的根本）。
        for (seed in seeds.values) for (dark in listOf(false, true)) assertEquals(Schemes.fromSeed(seed, dark), Schemes.fromSeed(seed, dark))
    }

    @Test
    fun primaryOfMatchesTheScheme() {
        for (seed in seeds.values) for (dark in listOf(false, true)) {
            assertEquals(Schemes.fromSeed(seed, dark).primary, Schemes.primaryOf(seed, dark))
        }
    }

    @Test
    fun presetsAreDistinctAndKeepTheirHue() {
        val hues = Schemes.PRESET_HUES
        for (i in hues.indices) for (j in i + 1 until hues.size) {
            assertTrue("预设 $i 和 $j 太近", Tones.hueDistance(hues[i], hues[j]) >= 25)
        }
        for (h in hues) {
            val seed = Schemes.accentSeed(h)
            assertTrue("预设 $h 的种子色相 %.1f".format(Schemes.hueOf(seed)), Tones.hueDistance(Schemes.hueOf(seed), h) < 3)
            for (dark in listOf(false, true)) {
                val r = Schemes.fromSeed(seed, dark)
                need("预设 $h onPrimary", r.onPrimary, r.primary, 4.5)
            }
        }
        // 色相滑条：绕一圈也落在 0～360 里。
        assertTrue(Tones.hueDistance(Schemes.hueOf(Schemes.accentSeed(370.0)), 10.0) < 3)
        assertTrue(Tones.hueDistance(Schemes.hueOf(Schemes.accentSeed(-20.0)), 340.0) < 3)
    }

    @Test
    fun pickSeedPrefersAColorfulOne() {
        val gray = 0xFF7A7A7A.toInt()
        val red = 0xFFD03030.toInt()
        val blue = 0xFF3050C0.toInt()
        assertEquals("灰蒙蒙的主色后面有红：选红", red, Schemes.pickSeed(listOf(gray, red, blue)))
        assertEquals("主色有颜色：选主色", blue, Schemes.pickSeed(listOf(blue, red)))
        assertEquals("都是灰的：选主色", gray, Schemes.pickSeed(listOf(gray, 0xFF303030.toInt())))
        assertEquals(null, Schemes.pickSeed(emptyList()))
    }

    @Test
    fun builtinPaletteIsUnchanged() {
        // 内置配色照旧（终端的 Tokyo Night），作为一个选项留着。
        assertEquals(0xFF1A1B26.toInt(), Builtin.darkBackground.value.toArgbInt())
        assertEquals(0xFFBB9AF7.toInt(), Builtin.dark.accent.value.toArgbInt())
        assertEquals(0xFF9854F1.toInt(), Builtin.light.accent.value.toArgbInt())
    }

    /** Compose 的 Color.value 是打包过的 ULong；sRGB 的颜色高 32 位就是 ARGB。 */
    private fun ULong.toArgbInt(): Int = (this shr 32).toInt()
}
