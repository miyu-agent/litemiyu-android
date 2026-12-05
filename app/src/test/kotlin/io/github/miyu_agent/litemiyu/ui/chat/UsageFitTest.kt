package io.github.miyu_agent.litemiyu.ui.chat

import io.github.miyu_agent.litemiyu.ui.chat.TurnFooterTest.Companion.fake
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 输入框下面那一行（只写用量）放不下时怎么省（docs/02 第二十节，项目主人 2026-12-04 定）：从右往左先省花费，再把「缓存命中」缩成「缓存」，
 * 再省缓存，最后省累计；后台任务的入口排在它们后面，最后缩成图标加个数、不整个省掉；圆环一直留着（[usageRow] 不碰它，宽度里一直算着）。
 * 量宽度照 [fake]（拉丁 18 px、中文 36 px，乘字体缩放）。
 */
class UsageFitTest {
    private val zh = UsageTexts("累计 8.9k", "缓存命中 61%", "缓存 61%", "$0.0008")
    private val en = UsageTexts("Total 8.9k", "Cache hits 61%", "Cache 61%", "$0.0008")

    /** 圆环和内边距占的（像素）；入口全写、缩短时各多宽。 */
    private val RING = 120
    private fun width(scale: Double, jobsFull: String = "1 个后台命令") = { cells: List<String>, jobs: JobsForm ->
        val m = fake(scale)
        RING + (if (cells.isEmpty()) 0 else m(cells.joinToString(SEP))) + when (jobs) {
            JobsForm.FULL -> m(jobsFull) + 72
            JobsForm.SHORT -> (m("1") + 72 + 42)
            JobsForm.NONE -> 0
        }
    }

    private fun cellsAt(texts: UsageTexts, room: Int, jobs: Boolean = false, scale: Double = 1.0) = usageRow(texts, jobs, room, width(scale))

    @Test
    fun everythingFitsOnAWideRow() {
        assertEquals(UsageRow(listOf("累计 8.9k", "缓存命中 61%", "$0.0008"), JobsForm.NONE), cellsAt(zh, 2000))
        assertEquals(UsageRow(listOf("累计 8.9k", "缓存命中 61%", "$0.0008"), JobsForm.FULL), cellsAt(zh, 2000, jobs = true))
    }

    @Test
    fun eachStepDropsOrShortensFromTheRight() {
        // 一步一步收窄，记下每个宽度下的样子：次序只能是这一种
        val seen = LinkedHashSet<List<String>>()
        for (room in 2000 downTo 0 step 2) seen += cellsAt(zh, room).cells
        assertEquals(
            listOf(
                listOf("累计 8.9k", "缓存命中 61%", "$0.0008"),
                listOf("累计 8.9k", "缓存命中 61%"),
                listOf("累计 8.9k", "缓存 61%"),
                listOf("累计 8.9k"),
                emptyList(),
            ),
            seen.toList(),
        )
    }

    @Test
    fun theJobsEntryGoesAfterTotalCacheAndCostAndNeverVanishes() {
        val seen = LinkedHashSet<UsageRow>()
        for (room in 2000 downTo 0 step 2) seen += cellsAt(en, room, jobs = true)
        assertEquals(
            listOf(
                UsageRow(listOf("Total 8.9k", "Cache hits 61%", "$0.0008"), JobsForm.FULL),
                UsageRow(listOf("Total 8.9k", "Cache hits 61%"), JobsForm.FULL),
                UsageRow(listOf("Total 8.9k", "Cache 61%"), JobsForm.FULL),
                UsageRow(listOf("Total 8.9k"), JobsForm.FULL),
                UsageRow(emptyList(), JobsForm.FULL),
                UsageRow(emptyList(), JobsForm.SHORT),
            ),
            seen.toList(),
        )
        // 窄到什么都放不下：入口缩成图标加个数还在（卡住的字界面上截短给它让位）
        assertEquals(UsageRow(emptyList(), JobsForm.SHORT), cellsAt(en, 0, jobs = true))
    }

    @Test
    fun missingCellsLeaveNoGap() {
        // 旧的核心只有花费；核心还没有累计时只有花费；没有缓存命中率时缩短那一步跳过
        assertEquals(listOf("¥0.01"), cellsAt(UsageTexts(null, null, null, "¥0.01"), 2000).cells)
        assertEquals(emptyList<String>(), cellsAt(UsageTexts(null, null, null, "¥0.01"), RING + 10).cells)
        val noHit = UsageTexts("累计 120M", null, null, "$0.42")
        val seen = LinkedHashSet<List<String>>()
        for (room in 1000 downTo 0 step 2) seen += cellsAt(noHit, room).cells
        assertEquals(listOf(listOf("累计 120M", "$0.42"), listOf("累计 120M"), emptyList()), seen.toList())
    }

    @Test
    fun onAPhoneAtEveryFontScale() {
        // 1080 宽的屏幕（480 dpi，12sp 的字中文约 36 像素一个）：没有入口时三种字体都全放得下
        val phone = 1080
        for (scale in listOf(1.0, 1.15, 1.3)) {
            assertEquals("字体 $scale", listOf("累计 8.9k", "缓存命中 61%", "$0.0008"), usageRow(zh, false, phone, width(scale)).cells)
        }
        // 有入口：字体 1.0 全放得下，1.15、1.3 先省花费，入口在
        assertEquals(UsageRow(listOf("累计 8.9k", "缓存命中 61%", "$0.0008"), JobsForm.FULL), usageRow(zh, true, phone, width(1.0)))
        for (scale in listOf(1.15, 1.3)) {
            assertEquals("字体 $scale", UsageRow(listOf("累计 8.9k", "缓存命中 61%"), JobsForm.FULL), usageRow(zh, true, phone, width(scale)))
        }
        // 英文、字体 1.3、入口最长的写法：花费、缓存都让了，累计和入口在
        assertEquals(UsageRow(listOf("Total 8.9k"), JobsForm.FULL), usageRow(en, true, phone, width(1.3, "Background tasks: 12")))
    }

    @Test
    fun theRingTextAndEntryAreOneWholeCenteredOnTheRow() {
        val room = 1080
        // 一个整体照整行居中：带入口的宽了，整体一样居中（中线不动）
        assertEquals(390, usageRowX(room, width = 300, start = 90, end = 24))
        assertEquals(240, usageRowX(room, width = 600, start = 90, end = 24))
        assertEquals(room / 2, usageRowX(room, width = 600, start = 90, end = 24) + 600 / 2)
        // 只有入口：入口自己居中
        assertEquals(480, usageRowX(room, width = 120, start = 90, end = 24))
        // 入口长到一半时整体在两者之间（出现时一帧一帧地挪，不跳）
        val a = usageRowX(room, width = 300, start = 90, end = 24)
        val half = usageRowX(room, width = 300 + 150, start = 90, end = 24)
        val b = usageRowX(room, width = 600, start = 90, end = 24)
        assertTrue(half in b..a)
        // 放不下：左边不小于左边距
        assertEquals(90, usageRowX(room, width = 1000, start = 90, end = 24))
        // 数字变宽两边各伸一半：中线不动
        assertEquals(usageRowX(room, 300, 90, 24) + 300 / 2, usageRowX(room, 340, 90, 24) + 340 / 2)
    }
}
