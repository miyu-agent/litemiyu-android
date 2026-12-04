package io.github.miyu_agent.litemiyu.ui.chat

import io.github.miyu_agent.litemiyu.ui.chat.TurnFooterTest.Companion.fake
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 输入框第二行中间的模型（docs/02 第二十节）：只写模型编号的最后一段，后面「 · 思考程度」；放不下先省思考程度，再从末尾截掉加「…」，
 * 开头不出现省略号；供应商名不写。量宽度照 [fake]（拉丁 18 px、中文和表情 36 px，乘字体缩放）。
 */
class ModelFitTest {
    @Test
    fun onlyTheLastSegmentAndTheEffort() {
        val m = fake(1.0)
        assertEquals(ModelChip("deepseek-v4.1-flash", "高"), modelChip("opencode-go/deepseek-v4.1-flash", "高", 2000, m))
        assertEquals(ModelChip("deepseek-v4.1-flash", null), modelChip("clinepass/cline-pass/deepseek-v4.1-flash", null, 2000, m))
        assertEquals(ModelChip("gpt-4o", "High"), modelChip("gpt-4o", "High", 2000, m))
    }

    @Test
    fun theEffortGoesFirstThenTheNameIsClippedAtTheEnd() {
        val m = fake(1.0)
        val name = "deepseek-v4.1-flash" // 19 个拉丁字：342 px；「 · 高」再加 90 px
        assertEquals(ModelChip(name, "高"), modelChip("opencode-go/$name", "高", 432, m))
        assertEquals("差一个像素：先省思考程度", ModelChip(name, null), modelChip("opencode-go/$name", "高", 431, m))
        assertEquals(ModelChip(name, null), modelChip("opencode-go/$name", "高", 342, m))
        val clipped = modelChip("opencode-go/$name", "高", 341, m)
        assertNull(clipped.effort)
        assertTrue(clipped.name.endsWith(ELLIPSIS))
        assertFalse("开头不出现省略号", clipped.name.startsWith(ELLIPSIS))
        assertTrue(m(clipped.name) <= 341)
        assertEquals("deepseek-v4.1-fl…", clipped.name)
    }

    @Test
    fun theLongestNamesAtEveryFontScaleStayInsideTheRoom() {
        // 1080 宽：第二行减掉加号、发送键（各 48dp = 144 px）、两边的内边距和箭头，模型那一格的字约 600 px
        val names = listOf(
            "magpie/opencode-go/deepseek-v4.1-flash",
            "openrouter/anthropic/claude-3.7-sonnet:thinking-extended-preview-2026-12",
            "自建/通义千问-max-超长的模型名字-最新版🙂",
        )
        for (scale in listOf(1.0, 1.15, 1.3)) {
            val m = fake(scale)
            for (n in names) {
                for (effort in listOf(null, "高", "Extra high")) {
                    val chip = modelChip(n, effort, 600, m)
                    val shown = chip.name + (chip.effort?.let { SEP + it } ?: "")
                    assertTrue("$n $effort 字体 $scale：$shown", m(shown) <= 600)
                    assertFalse(chip.name.startsWith(ELLIPSIS))
                    assertFalse("供应商名不写：$shown", chip.name.contains('/'))
                }
            }
        }
        // 1.0 下最常见的那个放得下思考程度
        assertEquals(ModelChip("deepseek-v4.1-flash", "高"), modelChip("magpie/opencode-go/deepseek-v4.1-flash", "高", 600, fake(1.0)))
    }

    @Test
    fun clippingNeverSplitsAnEmoji() {
        val chip = modelChip("自建/模型🙂🙂🙂", null, 36 * 3 + 36, fake(1.0))
        assertEquals("模型🙂…", chip.name)
    }
}
