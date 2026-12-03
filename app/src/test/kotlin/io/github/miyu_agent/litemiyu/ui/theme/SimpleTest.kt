package io.github.miyu_agent.litemiyu.ui.theme

import io.github.miyu_agent.litemiyu.ui.theme.Tones.contrast
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「简洁」的配色（[Simple]，docs/02 第十五节）：定好的六个值照派工单，各对的对比度——正文 7:1 以上、次要的字 4.5:1 以上、
 * 更淡的字 3:1 以上（对底、对抬高一层的面都算）；强调色上的字、强调色当字用、出错警告成功增删对底 4.5:1 以上。
 */
class SimpleTest {
    private fun need(what: String, fg: Int, bg: Int, min: Double) {
        val cr = contrast(fg, bg)
        assertTrue("$what 对比度 %.2f 不到 %.1f".format(cr, min), cr >= min)
    }

    private fun each(check: (tag: String, r: Roles) -> Unit) {
        for (a in SimpleAccent.entries) for (dark in listOf(false, true)) check("${a.id} ${if (dark) "深" else "浅"}", Simple.roles(a, dark))
    }

    @Test
    fun fixedValuesAreTheBrief() {
        val l = Simple.roles(SimpleAccent.BLUE, dark = false)
        assertEquals(listOf(0xFFFFFFFF, 0xFFF4F4F5, 0xFFE4E4E7, 0xFF18181B, 0xFF52525B, 0xFF71717A).map { it.toInt() },
            listOf(l.background, l.surfaceContainer, l.outlineVariant, l.onSurface, l.onSurfaceVariant, l.faint))
        val d = Simple.roles(SimpleAccent.BLUE, dark = true)
        assertEquals(listOf(0xFF111113, 0xFF1C1C1F, 0xFF2E2E32, 0xFFECECEE, 0xFFA1A1AA, 0xFF8B8B93).map { it.toInt() },
            listOf(d.background, d.surfaceContainer, d.outlineVariant, d.onSurface, d.onSurfaceVariant, d.faint))
        assertEquals(0xFF3A63C9.toInt(), l.primary)
        assertEquals(0xFF7AA2F7.toInt(), d.primary)
        // 窗口的底色（themes.xml 的 window_background 深色那一个）和「简洁」深色的底一样。
        assertEquals(0xFF111113.toInt(), Simple.background(true))
    }

    @Test
    fun textLevels() = each { tag, r ->
        // 正文、次要、更淡：对底、对抬高一层的面（气泡、代码块、面板）、对最高的那一层（输入框、勾选框的底）。
        for ((s, bg) in mapOf("底" to r.background, "面" to r.surfaceContainer, "高" to r.surfaceContainerHigh)) {
            need("$tag 正文/$s", r.onSurface, bg, 7.0)
            need("$tag 次要/$s", r.onSurfaceVariant, bg, 4.5)
            need("$tag 更淡/$s", r.faint, bg, 3.0)
        }
        need("$tag 更淡/最高", r.faint, r.surfaceContainerHighest, 3.0)
    }

    @Test
    fun accentAndOnColors() = each { tag, r ->
        need("$tag 强调色上的字", r.onPrimary, r.primary, 4.5)
        need("$tag 强调色当字/底", r.primary, r.background, 4.5)
        need("$tag 强调色当字/面", r.primary, r.surfaceContainer, 4.5)
        need("$tag 淡强调底上的字", r.onPrimaryContainer, r.primaryContainer, 7.0)
        need("$tag 次要按钮上的字", r.onSecondary, r.secondary, 4.5)
        need("$tag 次要容器上的字", r.onSecondaryContainer, r.secondaryContainer, 7.0)
        need("$tag 出错按钮上的字", r.onError, r.error, 4.5)
        need("$tag 出错容器上的字", r.onErrorContainer, r.errorContainer, 7.0)
        need("$tag 提示条", r.inverseOnSurface, r.inverseSurface, 7.0)
    }

    @Test
    fun semanticColors() = each { tag, r ->
        val s = r.sem
        for ((name, fg) in mapOf("出错" to s.error, "警告" to s.warn, "成功" to s.good, "增" to s.added, "删" to s.removed)) {
            need("$tag $name/底", fg, r.background, 4.5)
            need("$tag $name/面", fg, r.surfaceContainer, 4.5)
        }
        // 差异行：增删的字（行首的 +、−）在自己的底色上，正文在增删的底色上。
        need("$tag 增/增底", s.added, s.addedBg, 4.5)
        need("$tag 删/删底", s.removed, s.removedBg, 4.5)
        need("$tag 正文/增底", r.onSurface, s.addedBg, 7.0)
        need("$tag 正文/删底", r.onSurface, s.removedBg, 7.0)
        // 核心退出的横幅、删会话的确认：出错的字、次要的字写在删的底色上。
        need("$tag 出错/删底", s.error, s.removedBg, 4.5)
        need("$tag 次要/删底", r.onSurfaceVariant, s.removedBg, 4.5)
    }

    @Test
    fun allOpaque() = each { tag, r ->
        for (v in listOf(r.primary, r.primaryContainer, r.surfaceContainerLow, r.sem.addedBg, r.sem.removedBg, r.errorContainer)) {
            assertEquals("$tag 不透明", 0xFF, (v ushr 24) and 0xFF)
        }
    }

    @Test
    fun simpleLmUsesNeutralTextForHeadingsAndCode() {
        val r = Simple.roles(SimpleAccent.PURPLE, dark = false)
        val lm = r.toSimpleLm()
        assertEquals(lm.text, lm.heading)
        assertEquals(lm.text, lm.code)
        assertEquals(lm.accent, lm.link)
    }
}
