package io.github.miyu_agent.litemiyu.ui.theme

import io.github.miyu_agent.litemiyu.markdown.code.Tok
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 代码着色的颜色（[Syntax]）：「简洁」五种强调色、壁纸生成的各种色相（含灰的、很淡的），明暗都算——每一种在代码会落的每一种底色上
 * 都有 4.5:1；注释比正文淡；八种颜色彼此分得开；生成的那一套色相跟着壁纸转、最多 15°。
 */
class SyntaxTest {
    /** 壁纸的种子：红、橙、黄绿、绿、青、蓝、紫、粉、很淡的蓝灰、纯灰。 */
    private val seeds = listOf(0xFFD0342C, 0xFFE07B1A, 0xFF9DB83A, 0xFF2FAB34, 0xFF1AA3A3, 0xFF3368C0, 0xFF7C3AED, 0xFFE05A9C, 0xFF8A93A0, 0xFF808080)
        .map { it.toInt() }

    private fun each(check: (tag: String, r: Roles, s: SyntaxRoles, dark: Boolean) -> Unit) {
        for (dark in listOf(false, true)) {
            for (a in SimpleAccent.entries) Simple.roles(a, dark).let { check("简洁 ${a.id} ${if (dark) "深" else "浅"}", it, Syntax.simple(it, dark), dark) }
            for (seed in seeds) Schemes.fromSeed(seed, dark).let {
                check("壁纸 %08X %s".format(seed, if (dark) "深" else "浅"), it, Syntax.generated(seed, it, dark), dark)
            }
        }
    }

    @Test
    fun everyColourIsReadableOnEveryBackground() = each { tag, r, s, _ ->
        val bgs = Syntax.backgrounds(r)
        for ((k, c) in s.all().withIndex()) {
            val worst = Syntax.worstContrast(c, bgs)
            assertTrue("$tag 第 $k 种 %08X 最低对比度 %.2f".format(c, worst), worst >= Syntax.MIN_CONTRAST - 0.01)
        }
    }

    @Test
    fun commentIsFainterThanText() = each { tag, r, s, _ ->
        val panel = r.surfaceContainer
        val comment = Tones.contrast(s.comment, panel)
        val text = Tones.contrast(r.onSurface, panel)
        assertTrue("$tag 注释 %.2f 比正文 %.2f 淡".format(comment, text), comment < text * 0.75)
        // 注释是灰的（没什么彩度），一眼和有颜色的几种分开
        assertTrue("$tag 注释彩度 %.3f".format(Tones.oklch(s.comment).c), Tones.oklch(s.comment).c < 0.04)
    }

    @Test
    fun theKindsAreDistinct() = each { tag, _, s, _ ->
        // 关键字、字符串、函数、类型、键几种色相彼此至少差 20°（数字和类型在 One Light 里本来就是两种很近的黄，不比）
        val hues = listOf(s.keyword, s.string, s.function, s.property).map { Tones.oklch(it).h }
        for (i in hues.indices) for (j in i + 1 until hues.size) {
            assertTrue("$tag 第 $i、$j 种色相差 %.0f°".format(Tones.hueDistance(hues[i], hues[j])), Tones.hueDistance(hues[i], hues[j]) >= 20)
        }
    }

    @Test
    fun simpleKeepsMiyuWebColoursWhereTheyAreReadable() {
        // 深色 One Dark 在「简洁」深色上本来就够，原样用；浅色几种不够的只调了色调（色相不变）
        for (dark in listOf(false, true)) {
            val base = Syntax.base(dark)
            val got = Syntax.simple(Simple.roles(SimpleAccent.BLUE, dark), dark)
            for ((b, g) in base.all().zip(got.all())) {
                if (Syntax.worstContrast(b, Syntax.backgrounds(Simple.roles(SimpleAccent.BLUE, dark))) >= Syntax.MIN_CONTRAST) {
                    assertEquals(b, g)
                } else if (Tones.oklch(b).c > 0.03) {
                    assertTrue("%08X → %08X 色相不变".format(b, g), Tones.hueDistance(Tones.oklch(b).h, Tones.oklch(g).h) < 6)
                    assertTrue("往远离底色的一边挪", if (dark) Tones.tone(g) > Tones.tone(b) else Tones.tone(g) < Tones.tone(b))
                }
            }
        }
    }

    @Test
    fun generatedLeansTowardTheWallpaperAtMostFifteenDegrees() {
        for (dark in listOf(false, true)) for (seed in seeds.take(8)) {
            val base = Syntax.base(dark)
            val hue = Schemes.hueOf(seed)
            val got = Syntax.generated(seed, Schemes.fromSeed(seed, dark), dark)
            for ((b, g) in listOf(base.keyword to got.keyword, base.string to got.string, base.function to got.function)) {
                val turned = Tones.hueDistance(Tones.oklch(b).h, Tones.oklch(g).h)
                assertTrue("%08X 转了 %.1f°".format(seed, turned), turned <= 16.5)
                assertTrue("往主色那边转", Tones.hueDistance(Tones.oklch(g).h, hue) <= Tones.hueDistance(Tones.oklch(b).h, hue) + 1)
            }
        }
    }

    @Test
    fun everyTokHasAStyleAndCommentsAreItalic() {
        val lm = Simple.roles(SimpleAccent.BLUE, dark = false).toSimpleLm(false)
        assertEquals(Tok.COUNT, lm.syntax.styles.size)
        assertEquals(androidx.compose.ui.text.font.FontStyle.Italic, lm.syntax.styles[Tok.COMMENT].fontStyle)
        assertEquals(lm.added, lm.syntax.styles[Tok.ADDED].color)
        assertEquals(lm.removed, lm.syntax.styles[Tok.REMOVED].color)
    }
}
