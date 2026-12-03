package io.github.miyu_agent.litemiyu.ui.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.roundToInt

/**
 * 一轮下面那一行：先认出哪一段是模型；放不下时依次去掉供应商编号、只留最后一段、折成两行，最后才从前面省略，
 * 哪一段都不会被挤到只剩一两个字符或者空的。
 *
 * 量字宽用假的：12sp 的字在密度 3 的屏幕上，拉丁字母、数字约 0.5em（18 px），中文 1em（36 px），表情和省略号按 1em 算，
 * 再乘字体缩放。真机 1080 宽时这一行的字可用 828 px（左边距 16dp、图标 20dp、右边距 4dp、复制按钮 44dp）。
 */
class TurnFooterTest {
    @Test
    fun theModelPartIsFoundByNameOrBySlash() {
        val parts = listOf("19:46", "deepseek/deepseek-v4.1-flash", "16.9s", "13.9k(C68%)", "101 tok/s")
        assertEquals(1, modelIndex(parts, "deepseek/deepseek-v4.1-flash"))
        assertEquals(1, modelIndex(parts, "deepseek-v4.1-flash"))
        assertEquals(1, modelIndex(parts, null))
        assertEquals(-1, modelIndex(listOf("已中断"), null))
        assertEquals(1, modelIndex(REAL, "opencode-go/deepseek-v4.1-flash"))
    }

    @Test
    fun theModelShrinksByDroppingTheProviderThenEverythingBeforeTheLastSlash() {
        assertEquals(listOf(MODEL, "opencode-go/deepseek-v4.1-flash", "deepseek-v4.1-flash"), modelVariants(MODEL))
        assertEquals(listOf("deepseek/deepseek-v4.1-flash", "deepseek-v4.1-flash"), modelVariants("deepseek/deepseek-v4.1-flash"))
        assertEquals(listOf("m1"), modelVariants("m1"))
    }

    @Test
    fun aShortModelStaysOnOneLineAsIs() {
        val parts = listOf("12:54", "fake/m1", "0.5s", "6.2k(C0%)", "238 tok/s")
        assertEquals(listOf(parts.joinToString(SEP)), footerLines(parts, 1, PHONE, fake(1.0)))
    }

    @Test
    fun onOneLineTheProviderGoesFirstThenTheModelKeepsOnlyItsLastSegment() {
        val all = REAL.joinToString(SEP)
        val noProvider = all.replace("magpie/", "")
        val last = all.replace("magpie/opencode-go/", "")
        val m = fake(1.0)
        assertEquals(listOf(all), footerLines(REAL, 1, m(all), m))
        assertEquals(listOf(noProvider), footerLines(REAL, 1, m(all) - 1, m))
        assertEquals(listOf(last), footerLines(REAL, 1, m(noProvider) - 1, m))
    }

    @Test
    fun onAPhoneTheRealModelFoldsIntoTwoLinesInsteadOfVanishing() {
        // 真机截图上的那一行：1.0 倍时模型整个放得进第一行。
        assertEquals(
            listOf("13:20 · magpie/opencode-go/deepseek-v4.1-flash", "7m 42s · 66.2k(C95%) · 127 tok/s"),
            footerLines(REAL, 1, PHONE, fake(1.0)),
        )
        // 1.3 倍：第一行先去掉供应商编号，再只留最后一段。
        assertEquals(
            listOf("13:20 · deepseek-v4.1-flash", "7m 42s · 66.2k(C95%) · 127 tok/s"),
            footerLines(REAL, 1, PHONE, fake(1.3)),
        )
    }

    @Test
    fun atTheLargestFontTheModelKeepsItsTailAndTheRestWrapsWithoutCutting() {
        // 2.0 倍（Android 14 起最大）：一行 23 个拉丁字符。「13:20 · 」8 个、省略号算两个，模型留 13 个。
        val lines = footerLines(REAL, 1, PHONE, fake(2.0))
        assertEquals(listOf("13:20 · …ek-v4.1-flash", "7m 42s · 66.2k(C95%)", "127 tok/s"), lines)
    }

    @Test
    fun whenEvenTheShortestFirstLineDoesNotFitTheTimeGetsItsOwnLine() {
        val m = fake(1.0)
        // 只够 16 个拉丁字符：「13:20 · …」加 12 个字符放不下。
        val lines = footerLines(REAL, 1, 16 * 18, m)
        assertEquals("13:20", lines[0])
        assertEquals("deepseek-v4.1-flash".takeLast(14), lines[1].removePrefix(ELLIPSIS))
        assertTrue(lines[1].startsWith(ELLIPSIS))
        assertEquals(listOf("7m 42s", "66.2k(C95%)", "127 tok/s"), lines.drop(2))
    }

    @Test
    fun aChineseModelNameKeepsItsTailAndAtLeastTwelveCharacters() {
        val model = "本地/通义千问/通义千问-长上下文增强版-二〇二六年冬季"
        val parts = listOf("13:20", model, "2.0s", "1.2k(C50%)", "30 tok/s")
        assertEquals(listOf(model, "通义千问/通义千问-长上下文增强版-二〇二六年冬季", "通义千问-长上下文增强版-二〇二六年冬季"), modelVariants(model))
        val lines = footerLines(parts, 1, PHONE, fake(1.3))
        val shown = lines[0].removePrefix("13:20$SEP")
        assertTrue(shown, shown.startsWith(ELLIPSIS))
        val tail = shown.removePrefix(ELLIPSIS)
        assertTrue(tail, "通义千问-长上下文增强版-二〇二六年冬季".endsWith(tail))
        assertTrue(tail, tail.codePointCount(0, tail.length) >= MIN_KEEP)
        assertEquals("2.0s · 1.2k(C50%) · 30 tok/s", lines[1])
    }

    @Test
    fun theTailIsCutOnCharacterBoundaries() {
        val m = fake(1.0)
        val name = "a-very-long-local-model-name-模型二🙂"
        val cut = keepTail(name, "", 20 * 18, m)
        // 省略号 36 px，剩下 324 px：表情和三个中文 144 px，再 10 个拉丁字母；表情没有被劈开。
        assertEquals("…odel-name-模型二🙂", cut)
        // 短于 12 个字符的不省略。
        assertEquals("模型二🙂", keepTail("模型二🙂", "", 1, m))
    }

    @Test
    fun noPartIsEverSqueezedAtAnyWidthOrFontScale() {
        val models = listOf(MODEL, "本地/通义千问/通义千问-长上下文增强版-二〇二六年冬季", "fake/m1", "deepseek/deepseek-v4.1-flash")
        for (model in models) for (scale in listOf(0.85, 1.0, 1.3, 1.5, 2.0)) for (room in 200..1600 step 37) {
            val parts = listOf("13:20", model, "7m 42s", "66.2k(C95%)", "127 tok/s")
            val m = fake(scale)
            val lines = footerLines(parts, 1, room, m)
            val where = "$model × $scale @ $room → $lines"
            assertTrue(where, lines.none { it.isBlank() })
            // 别的段都整段在，次序不变。
            val segs = lines.flatMap { it.split(SEP) }
            assertEquals(where, listOf("13:20", "7m 42s", "66.2k(C95%)", "127 tok/s"), segs.filterIndexed { i, _ -> i != 1 })
            // 模型那一段是缩短的一种，或者是某一种的尾巴、至少 12 个字符。
            val shown = segs[1]
            if (shown.startsWith(ELLIPSIS)) {
                val tail = shown.removePrefix(ELLIPSIS)
                assertTrue(where, model.endsWith(tail) && tail.codePointCount(0, tail.length) >= MIN_KEEP)
            } else {
                assertTrue(where, shown in modelVariants(model))
            }
            // 每一段（12 个字符的尾巴也算）单独放得下的宽度上，每一行都放得下。
            val tail12 = model.substring(model.offsetByCodePoints(model.length, -minOf(MIN_KEEP, model.codePointCount(0, model.length))))
            if (room >= m(ELLIPSIS + tail12) && room >= m("66.2k(C95%)")) {
                assertTrue(where, lines.all { m(it) <= room })
            }
        }
    }

    @Test
    fun withoutAModelThePartsWrapWhole() {
        val m = fake(2.0)
        assertEquals(listOf("已中断"), footerLines(listOf("已中断"), -1, PHONE, m))
        assertEquals(listOf("13:20 · 7m 42s", "66.2k(C95%)"), footerLines(listOf("13:20", "7m 42s", "66.2k(C95%)"), -1, 16 * 36, m))
        assertEquals(emptyList<String>(), footerLines(emptyList(), -1, PHONE, m))
    }

    companion object {
        const val MODEL = "magpie/opencode-go/deepseek-v4.1-flash"
        val REAL = listOf("13:20", MODEL, "7m 42s", "66.2k(C95%)", "127 tok/s")
        const val PHONE = 828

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
    }
}
