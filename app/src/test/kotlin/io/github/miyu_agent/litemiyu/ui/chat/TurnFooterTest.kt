package io.github.miyu_agent.litemiyu.ui.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.roundToInt

/**
 * 一轮下面那一行（[footerRows]：照终端 `lm2-ui/src/ui/done_row.rs` 的 `pieces`，加上项目主人 2026-12-03 晚定的两条：第一行不只有时刻、
 * 模型接不进第一行时先缩短；复制按钮只和最后一行并排）。放不下时只在「 · 」处折行，折下来的那一行以「· 」打头；一段比一整行还宽时
 * 才从末尾截掉加 `…`，开头永远不出现省略号。
 *
 * 两种量字宽：[cols] 照终端按列数；[fake] 照手机上的像素：12sp 的字在密度 3 的屏幕上，拉丁字母、数字约 0.5em（18 px），中文 1em
 * （36 px），表情和省略号按 1em 算，再乘字体缩放。真机 360dp 宽时这一行的字可用 [PHONE] px（左边距 16dp、图标 13dp 加 6dp、
 * 右边距 4dp），复制按钮在最后一行占 [BUTTON] px（34dp）。
 */
class TurnFooterTest {
    private fun rows(parts: List<String>, room: Int, button: Int, m: (String) -> Int = cols, model: Int = 1) =
        footerRows(parts, model, room, button, m)

    @Test
    fun everythingOnOneLineWhenItFits() {
        val r = rows(MAGPIE, 80, 4)
        assertEquals(listOf(MAGPIE.joinToString(SEP)), r.lines)
        assertEquals(ModelForm.FULL, r.form)
    }

    @Test
    fun theFullModelStaysOnTheFirstLineAndTheRestWrapsOnce() {
        // 项目主人 2026-12-03 晚的真机截图：原来排成「▣ 21:13」「· magpie/…」「· 40.1s · …」三行。
        val r = rows(MAGPIE, 50, 4)
        assertEquals(listOf("21:13 · $FULL", "· 40.1s · 1.2k(C0%) · 1 tok/s"), r.lines)
        assertEquals(ModelForm.FULL, r.form)
        // 真机的宽度、字体 1.0：同样两行，模型写全
        val phone = rows(MAGPIE, PHONE, BUTTON, fake(1.0))
        assertEquals(listOf("21:13 · $FULL", "· 40.1s · 1.2k(C0%) · 1 tok/s"), phone.lines)
    }

    @Test
    fun theModelIsShortenedOneStepBeforeItWraps() {
        val r = rows(MAGPIE, 40, 4)
        assertEquals(listOf("21:13 · magpie/deepseek-v4.1-flash", "· 40.1s · 1.2k(C0%) · 1 tok/s"), r.lines)
        assertEquals(ModelForm.SHORT, r.form)
    }

    @Test
    fun theModelIsShortenedTwoStepsAndTheLastCellMakesWayForTheButton() {
        // 只写最后一段才接得进第一行；第二行连按钮放不下，最后一格折到第三行，按钮跟着它
        val r = rows(MAGPIE, 30, 4)
        assertEquals(listOf("21:13 · deepseek-v4.1-flash", "· 40.1s · 1.2k(C0%)", "· 1 tok/s"), r.lines)
        assertEquals(ModelForm.BARE, r.form)
        // 没有按钮时第二行放得下
        assertEquals(listOf("21:13 · deepseek-v4.1-flash", "· 40.1s · 1.2k(C0%) · 1 tok/s"), rows(MAGPIE, 30, 0).lines)
    }

    @Test
    fun theModelTakesItsOwnLineOnlyWhenEvenTheLastSegmentDoesNotFitAfterTheTime() {
        // 「21:13 · deepseek-v4.1-flash」27 列放不进 24 列：模型自己占一行，用这一行放得下的最全的写法
        val r = rows(MAGPIE, 24, 4)
        assertEquals(listOf("21:13", "· deepseek-v4.1-flash", "· 40.1s · 1.2k(C0%)", "· 1 tok/s"), r.lines)
        assertEquals(ModelForm.BARE, r.form)
        // 自己一行放得下供应商加最后一段时就写它
        val wide = rows(listOf("下午 11:20", FULL, "40.1s"), 30, 0)
        assertEquals(listOf("下午 11:20", "· magpie/deepseek-v4.1-flash", "· 40.1s"), wide.lines)
        assertEquals(ModelForm.SHORT, wide.form)
        // 连最后一段自己一行都放不下：从末尾截掉加 …
        val narrow = rows(MAGPIE, 15, 4)
        assertEquals("· deepseek-v4.…", narrow.lines[1])
        assertTrue(narrow.lines.toString(), narrow.lines.all { cols(it) <= 15 })
        assertTrue(narrow.lines.toString(), narrow.lines.none { it.startsWith(ELLIPSIS) })
    }

    @Test
    fun theFirstLineIsNeverOnlyTheTimeUnlessTheBareModelCannotFollowIt() {
        for (scale in listOf(1.0, 1.15, 1.3)) {
            val m = fake(scale)
            for (parts in listOf(MAGPIE, REAL)) {
                for (room in 200..1400 step 7) {
                    val r = rows(parts, room, BUTTON, m)
                    val where = "字体 $scale、$room px：${r.lines}"
                    assertTrue(where, r.lines.dropLast(1).all { m(it) <= room })
                    assertTrue(where, m(r.lines.last()) <= maxOf(room - BUTTON, 1))
                    assertTrue(where, r.lines.drop(1).all { it.startsWith(WRAP_LEAD) })
                    assertTrue(where, r.lines.none { it.startsWith(ELLIPSIS) })
                    if (r.lines.size > 1 && r.lines[0] == parts[0]) {
                        assertTrue(where, m(parts[0] + SEP + parts[1].substringAfterLast('/')) > room)
                    }
                }
            }
        }
    }

    @Test
    fun largerFontsShortenTheModelInsteadOfLeavingTheTimeAlone() {
        // 字体 1.3：写全接不进第一行，缩一档
        val r = rows(MAGPIE, PHONE, BUTTON, fake(1.3))
        assertEquals(listOf("21:13 · magpie/deepseek-v4.1-flash", "· 40.1s · 1.2k(C0%) · 1 tok/s"), r.lines)
        assertEquals(ModelForm.SHORT, r.form)
        // 供应商 opencode-go、模型 deepseek-v4.1-flash（只有一个「/」，没有中间那一档）：字体 1.3 也写全
        val two = rows(REAL, PHONE, BUTTON, fake(1.3))
        assertEquals(listOf("13:20 · $MODEL", "· 7m 42s · 66.2k(C95%) · 127 tok/s"), two.lines)
        assertEquals(ModelForm.FULL, two.form)
    }

    @Test
    fun chineseAndEmojiSegmentsAreNeverSplitInsideACharacter() {
        val parts = listOf("下午 1:20", "通义千问/通义千问-长上下文增强版-二〇二六年冬季🙂", "7分42秒", "6.6万(缓存95%)")
        val m = fake(1.0)
        for (room in listOf(200, 400, 828, 2000)) {
            val lines = rows(parts, room, BUTTON, m).lines
            val where = "$room：$lines"
            assertTrue(where, lines.all { m(it) <= room })
            assertTrue(where, lines.none { it.startsWith(ELLIPSIS) })
            // 没有被劈开的代理对（表情是两个 char）
            assertTrue(where, lines.all { l -> l.indices.none { Character.isHighSurrogate(l[it]) && (it + 1 >= l.length || !Character.isLowSurrogate(l[it + 1])) } })
        }
        // 模型只写最后一段也比一行宽：自己占一行，截在末尾，留着开头
        val cut = rows(parts, 400, BUTTON, m).lines
        assertTrue(cut.toString(), cut.any { it.startsWith("· 通义千问-") && it.endsWith(ELLIPSIS) })
    }

    @Test
    fun withoutAModelCellOnlyTheButtonRuleApplies() {
        // 终端 a_narrow_done_line_breaks_only_between_segments 的例子（没有标出模型那一格，照终端原样排）
        val parts = listOf("▣ 20:39", "dev/deepseek-v4.1-flash", "2.8s", "3.8k(C83%)")
        assertEquals(listOf("▣ 20:39", "· dev/deepseek-v4.1-flash", "· 2.8s · 3.8k(C83%)"), rows(parts, 25, 0, model = -1).lines)
        assertNull(rows(parts, 25, 0, model = -1).form)
    }

    @Test
    fun clipEndKeepsTheHeadAndWholeCharacters() {
        assertEquals("deepseek-v4.1-flash", clipEnd("deepseek-v4.1-flash", 19, cols))
        assertEquals("deepseek-v…", clipEnd("deepseek-v4.1-flash", 11, cols))
        assertEquals("模型…", clipEnd("模型二🙂", 5, cols))
        assertEquals("…", clipEnd("模型二🙂", 1, cols))
    }

    @Test
    fun modelTextForms() {
        assertEquals("magpie/deepseek-v4.1-flash", modelText(FULL, ModelForm.SHORT))
        assertEquals("deepseek-v4.1-flash", modelText(FULL, ModelForm.BARE))
        assertEquals(MODEL, modelText(MODEL, ModelForm.SHORT))
    }

    @Test
    fun emptyAndSingleSegments() {
        assertEquals(listOf("已中断"), rows(listOf("已中断"), PHONE, BUTTON, fake(1.0), model = -1).lines)
        assertEquals(emptyList<String>(), rows(emptyList(), PHONE, BUTTON, fake(1.0)).lines)
        assertFalse(rows(listOf("13:20", "7m 42s"), 10, 2, model = -1).lines.any { it.isEmpty() })
    }

    @Test
    fun aFullWidthDotIsSqueezedToThePeriodWidth() {
        // vivo 真机的系统字体：「·」约一个字宽（36 px），句点约 10 px
        assertEquals(-26f, dotSqueezePx(36f, 10f), 0.001f)
        // Roboto：「·」和句点差不多宽，不动
        assertEquals(0f, dotSqueezePx(10f, 9f), 0.001f)
        assertEquals(0f, dotSqueezePx(10f, 0f), 0.001f)
    }

    companion object {
        const val MODEL = "opencode-go/deepseek-v4.1-flash"
        const val FULL = "magpie/opencode-go/deepseek-v4.1-flash"
        val REAL = listOf("13:20", MODEL, "7m 42s", "66.2k(C95%)", "127 tok/s")
        val MAGPIE = listOf("21:13", FULL, "40.1s", "1.2k(C0%)", "1 tok/s")
        const val PHONE = 963
        const val BUTTON = 102

        /** 假的量字宽：拉丁 18 px、中文和表情和省略号 36 px，乘字体缩放。 */
        fun fake(scale: Double): (String) -> Int = { s ->
            var w = 0.0
            var i = 0
            while (i < s.length) {
                val cp = s.codePointAt(i)
                w += if (cp < 0x2000) 18.0 else 36.0
                i += Character.charCount(cp)
            }
            (w * scale).roundToInt()
        }

        /** 照终端按列数量（unicode-width 的做法：中日韩的字、全角、表情两列，别的一列，`…`、`▣` 一列）。 */
        val cols: (String) -> Int = { s ->
            var w = 0
            var i = 0
            while (i < s.length) {
                val cp = s.codePointAt(i)
                w += if (cp in 0x2E80..0x9FFF || cp in 0xF900..0xFAFF || cp in 0xFF00..0xFF60 || cp >= 0x1F300) 2 else 1
                i += Character.charCount(cp)
            }
            w
        }
    }
}
