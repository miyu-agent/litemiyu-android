package io.github.miyu_agent.litemiyu.ui.chat

import io.github.miyu_agent.litemiyu.ui.chat.TurnFooterTest.Companion.cols
import io.github.miyu_agent.litemiyu.ui.chat.TurnFooterTest.Companion.fake
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 输入框下面的状态行（照终端 `lm2-ui/src/ui/footer.rs` 和 `footer/tests.rs`，一条对一条）：左边从全到窄三种写法；放不下时先缩模型编号，
 * 再从右往左整段丢花费、累计，都丢了还放不下才收供应商名，上下文留到最后；左边实在放不下从末尾截，开头不出现省略号。
 * 和终端不同的一处：圆环（上下文）手机上一直留着（它也是打开用量面板的入口），左边截短给它让位。后台任务的入口（[Keep.JOBS]）
 * 和右边的格子一起排：花费、累计、供应商名先省，再省它，圆环不省。
 *
 * 和终端对照的几条按列数量（[cols]），左边照终端拼成「模型 供应商」、两段之间空 [GAP] 列；手机上的那一条按像素量（[fake]）。
 */
class StatusFitTest {
    /** 左右两段之间至少空几列（终端 `GAP`）。 */
    private val GAP = 2

    /** 右边留下的几格照「 · 」连起来有多宽（什么都不留时是 0）。 */
    private fun right(texts: List<String>, m: (String) -> Int) = { kept: List<Boolean> ->
        texts.filterIndexed { i, _ -> kept[i] }.joinToString(SEP).let { if (it.isEmpty()) 0 else m(it) }
    }

    private fun shown(texts: List<String>, kept: List<Boolean>) = texts.filterIndexed { i, _ -> kept[i] }.joinToString(SEP)

    @Test
    fun aNarrowLeftSideIsClippedWithAnEllipsisAtTheEnd() {
        // 终端 a_narrow_left_side_is_clipped_with_an_ellipsis（2026-09-29 28 列实测：硬截，没有 `…`）。
        val left = "▣ 工作区 · deepseek-v4.1-flash dev"
        assertEquals(left, clipEnd(left, 40, cols))
        assertEquals("占满 22 列，最后一格是 …", "▣ 工作区 · deepseek-v…", clipEnd(left, 22, cols))
    }

    @Test
    fun fitDropsWholePartsFromTheRight() {
        // 终端 fit_drops_whole_parts_from_the_right（2026-11-14 项目主人：「如果宽度不够就从右往左依次省略」）。
        val texts = listOf("5.6k/1M(0.6%)", "Σ120M(C99%)", "$0.42")
        val keeps = listOf(Keep.CONTEXT, Keep.TOTAL, Keep.SPENT)
        fun fit(room: Int) = shown(texts, chooseCells(keeps, room, right(texts, cols)))
        assertEquals("5.6k/1M(0.6%) · Σ120M(C99%) · $0.42", fit(100))
        assertEquals("5.6k/1M(0.6%) · Σ120M(C99%)", fit(34))
        assertEquals("5.6k/1M(0.6%) · Σ120M(C99%)", fit(27))
        assertEquals("累计放不下：短的花费也不补上来", "5.6k/1M(0.6%)", fit(26))
        assertEquals("5.6k/1M(0.6%)", fit(13))
        // 终端这一格放不下时都不画；手机上圆环同时是打开用量面板的入口，一直留着（2026-12-04 定）
        assertEquals("上下文也放不下：手机上照样留着", "5.6k/1M(0.6%)", fit(12))
    }

    @Test
    fun aShortenedModelKeepsTheProviderNameUntilLast() {
        // 终端 a_shortened_model_keeps_the_provider_name_until_last（2026-10-23：供应商名「最后再缩」）。
        val model = "clinepass/cline-pass/deepseek-v4.1-flash"
        assertEquals(model, ModelForm.FULL.name(model))
        assertEquals("deepseek-v4.1-flash", ModelForm.SHORT.name(model))
        assertEquals("deepseek-v4.1-flash", ModelForm.BARE.name(model))
        assertTrue(ModelForm.FULL.provider && ModelForm.SHORT.provider)
        assertFalse(ModelForm.BARE.provider)
        assertEquals("m1", ModelForm.SHORT.name("m1"))
    }

    @Test
    fun aStuckStateGoesAfterTheTotal() {
        // 终端 tight_parts_join_with_a_space_and_drop_by_keep：卡住的红字比累计晚丢（手机上没有「压缩」那个小按钮）。
        val texts = listOf("203k/256k(79.3%)", "Σ1(C0%)", "上下文压缩失败")
        val keeps = listOf(Keep.CONTEXT, Keep.TOTAL, Keep.STATE)
        assertEquals("203k/256k(79.3%) · Σ1(C0%) · 上下文压缩失败", shown(texts, chooseCells(keeps, 60, right(texts, cols))))
        assertEquals("203k/256k(79.3%) · 上下文压缩失败", shown(texts, chooseCells(keeps, 40, right(texts, cols))))
    }

    /** 终端 `narrow` 那一组：编号很长的模型，宽度一档一档往下收，各剩什么；左右不叠。 */
    private fun row(provider: String, stuck: Boolean, width: Int): Pair<String, String> {
        val texts = mutableListOf("203k/1M(20.3%)", "Σ120M(C99%)", "$0.42")
        val keeps = mutableListOf(Keep.CONTEXT, Keep.TOTAL, Keep.SPENT)
        if (stuck) {
            texts += "Context compaction failed"
            keeps += Keep.STATE
        }
        fun left(form: ModelForm) = form.name(LONG) + if (form.provider) " $provider" else ""
        val fit = statusFit(keeps, width, GAP, { cols(left(it)) }, right(texts, cols))
        val r = shown(texts, fit.kept)
        val l = clipEnd(left(fit.form), if (r.isEmpty()) width else width - GAP - cols(r), cols)
        if (r.isNotEmpty()) assertTrue("$width 列叠了：$l | $r", cols(l) + GAP + cols(r) <= width)
        return l to r
    }

    @Test
    fun theTotalGoesBeforeTheProviderName_中文界面() {
        // 2026-12-01 项目主人：「footer隐藏逻辑（因为过窄）需要优化，总消耗应该比供应商更先隐藏」。
        val short = "deepseek-v4.1-flash-preview-0901 硅基流动"
        val bare = "deepseek-v4.1-flash-preview-0901"
        val all = "203k/1M(20.3%) · Σ120M(C99%) · $0.42"
        val two = "203k/1M(20.3%) · Σ120M(C99%)"
        val one = "203k/1M(20.3%)"
        val at = { w: Int -> row("硅基流动", false, w) }
        assertEquals("都放得下", "$LONG 硅基流动" to all, at(100))
        assertEquals("先缩模型编号", short to all, at(90))
        assertEquals("再丢花费", short to two, at(75))
        assertEquals("再丢累计，供应商名还在", short to one, at(65))
        assertEquals(short to one, at(57))
        assertEquals("最后才收供应商名", bare to one, at(56))
        assertEquals("上下文也放不下：圆环留着，左边从末尾截短", clipEnd(bare, 40 - GAP - cols(one), cols) to one, at(40))
        assertTrue(at(40).first.endsWith(ELLIPSIS))
    }

    @Test
    fun theTotalGoesBeforeTheProviderName_英文界面() {
        val short = "deepseek-v4.1-flash-preview-0901 openrouter"
        val bare = "deepseek-v4.1-flash-preview-0901"
        val stuck = "203k/1M(20.3%) · Context compaction failed"
        val all = "203k/1M(20.3%) · Σ120M(C99%) · $0.42 · Context compaction failed"
        val at = { w: Int -> row("openrouter", true, w) }
        assertEquals("$LONG openrouter" to all, at(140))
        assertEquals("先缩模型编号", short to all, at(120))
        assertEquals("再丢花费、累计，供应商名还在", short to stuck, at(100))
        assertEquals(short to stuck, at(94))
        assertEquals("最后才收供应商名", bare to stuck, at(85))
        assertEquals(bare to "203k/1M(20.3%)", at(70))
    }

    @Test
    fun onThePhoneTheLeftNeverStartsWithAnEllipsis() {
        // 手机上：真模型的编号（两种配法），360dp 宽（1080 px，这一行两边各 4dp）、字体 1.0 和 1.3。左边内边距 24dp、
        // 右边内边距 24dp 加圆环 14dp 和 6dp 的空。
        val pad = 72
        val ring = 42 + 18
        for ((model, provider) in listOf("opencode-go/deepseek-v4.1-flash" to "magpie", "deepseek-v4.1-flash" to "opencode-go")) {
            for (scale in listOf(1.0, 1.3)) {
                val m = fake(scale)
                val texts = listOf("", "Σ126.2k(C88%)", "$0.00212")
                val keeps = listOf(Keep.CONTEXT, Keep.TOTAL, Keep.SPENT)
                fun left(form: ModelForm) = form.name(model) + if (form.provider) "$SEP$provider" else ""
                val rightWidth = { kept: List<Boolean> ->
                    if (kept.none { it }) 0 else pad + ring + texts.filterIndexed { i, t -> kept[i] && t.isNotEmpty() }.joinToString(SEP).let(m)
                }
                val room = 1056
                val fit = statusFit(keeps, room, 0, { pad + m(left(it)) }, rightWidth)
                val l = clipEnd(left(fit.form), room - pad, m)
                val where = "$model / $provider 字体 $scale：$fit $l"
                assertFalse(where, l.startsWith(ELLIPSIS))
                assertTrue(where, fit.kept[0])
                assertTrue(where, pad + m(l) + rightWidth(fit.kept) <= room)
            }
        }
    }

    @Test
    fun theLongestModelAtFontScale13KeepsTheRingAndClipsTheLeft() {
        // 最长的模型名、字体 1.3：圆环在，左边截短（末尾「…」、开头没有），左右不叠
        val pad = 72
        val ring = 42 + 18
        val m = fake(1.3)
        val model = "opencode-go/deepseek-v4.1-flash-preview-0901-thinking-max-with-a-very-long-suffix"
        val provider = "magpie-proxy-asia-east"
        val texts = listOf("", "Σ126.2k(C88%)", "$0.00212")
        val keeps = listOf(Keep.CONTEXT, Keep.TOTAL, Keep.SPENT)
        fun left(form: ModelForm) = form.name(model) + if (form.provider) "$SEP$provider" else ""
        val rightWidth = { kept: List<Boolean> ->
            if (kept.none { it }) 0 else pad + ring + texts.filterIndexed { i, t -> kept[i] && t.isNotEmpty() }.joinToString(SEP).let(m)
        }
        val room = 1056
        val fit = statusFit(keeps, room, 0, { pad + m(left(it)) }, rightWidth)
        assertEquals(listOf(true, false, false), fit.kept)
        assertEquals(ModelForm.BARE, fit.form)
        val l = clipEnd(left(fit.form), room - pad - rightWidth(fit.kept), m)
        assertTrue(l, l.endsWith(ELLIPSIS) && !l.startsWith(ELLIPSIS))
        assertTrue(pad + m(l) + rightWidth(fit.kept) <= room)
    }

    @Test
    fun theJobsEntryGoesAfterTotalSpentAndProviderButBeforeTheRing() {
        // 后台任务的入口：比累计、花费、供应商名晚省，圆环不省（列数量：入口「2 个后台命令」两边各空一列）
        val texts = listOf("203k/1M(20.3%)", "Σ120M(C99%)", "$0.42")
        val entry = "2 个后台命令"
        val keeps = listOf(Keep.CONTEXT, Keep.TOTAL, Keep.SPENT, Keep.JOBS)
        val right = { kept: List<Boolean> ->
            texts.filterIndexed { i, _ -> kept[i] }.joinToString(SEP).let { if (it.isEmpty()) 0 else cols(it) } + if (kept[3]) cols(entry) + 2 else 0
        }
        fun at(width: Int): Triple<ModelForm, String, Boolean> {
            val fit = statusFit(keeps, width, GAP, { cols(ModelForm.SHORT.name(LONG).let { m -> if (it.provider) "$m 硅基流动" else m }) }, right)
            return Triple(fit.form, shown(texts, fit.kept.take(3)), fit.kept[3])
        }
        assertEquals(Triple(ModelForm.FULL, "203k/1M(20.3%) · Σ120M(C99%) · $0.42", true), at(110))
        assertEquals("先省花费、累计，入口在", Triple(ModelForm.SHORT, "203k/1M(20.3%)", true), at(73))
        assertEquals("再收供应商名，入口还在", Triple(ModelForm.BARE, "203k/1M(20.3%)", true), at(64))
        assertEquals("最后省入口，圆环不省", Triple(ModelForm.BARE, "203k/1M(20.3%)", false), at(50))
        assertEquals(Triple(ModelForm.BARE, "203k/1M(20.3%)", false), at(20))
    }

    private companion object {
        /** 编号很长的模型（终端 `narrow` 的 MODEL）。 */
        const val LONG = "clinepass/cline-pass/deepseek-v4.1-flash-preview-0901"
    }
}
