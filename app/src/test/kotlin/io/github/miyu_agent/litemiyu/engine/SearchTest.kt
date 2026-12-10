package io.github.miyu_agent.litemiyu.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 列表上面的搜索框（[Search]）：筛法换成终端的模糊搜索以后（帮手一百四十），中文、大小写、几段落在不同的字段、标点、空的结果、
 * 空的输入，和「筛并排」「只筛」两种。打分本身的测试在 `FuzzyTest`（终端的测试搬过来的）。
 */
class SearchTest {
    private data class M(val name: String, val id: String)

    private val models = listOf(
        M("DeepSeek V4.1 Flash", "opencode-go/deepseek-v4.1-flash"),
        M("DeepSeek Reasoner", "deepseek-reasoner"),
        M("GPT-4o mini", "gpt-4o-mini"),
        M("通义千问 Max", "qwen-max"),
        M("模型二🙂", "m2"),
    )

    private fun find(q: String) = Search.filter(models, q) { listOf(it.name, it.id) }.map { it.id }

    @Test
    fun caseDoesNotMatterAndLettersNeedNotTouch() {
        assertEquals(listOf("opencode-go/deepseek-v4.1-flash", "deepseek-reasoner"), find("DEEPSEEK"))
        assertEquals(listOf("gpt-4o-mini"), find("gPt"))
        // 原来整串包含的找不到的：字照先后、不必挨着
        assertEquals(listOf("opencode-go/deepseek-v4.1-flash"), find("dsflash"))
        assertEquals(listOf("gpt-4o-mini"), find("gpt4mini"))
    }

    @Test
    fun severalTermsMayLandInDifferentFields() {
        assertEquals(listOf("opencode-go/deepseek-v4.1-flash"), find("flash deepseek"))
        // 标点不算要找的字：「4.1」照「41」找
        assertEquals(listOf("opencode-go/deepseek-v4.1-flash"), find("  deepseek   4.1 "))
        assertEquals(listOf("opencode-go/deepseek-v4.1-flash"), find("go flash"))
    }

    @Test
    fun theBetterMatchComesFirst() {
        // 「reas」落在词头、挨着：Reasoner 排在只散着对上的前面
        assertEquals("deepseek-reasoner", find("reas").first())
    }

    @Test
    fun chineseAndEmoji() {
        assertEquals(listOf("qwen-max"), find("千问"))
        assertEquals(listOf("qwen-max"), find("max 通义"))
        assertEquals(listOf("m2"), find("模型🙂"))
    }

    @Test
    fun nothingMatchesAndEmptyQuery() {
        assertEquals(emptyList<String>(), find("claude"))
        assertEquals(models.map { it.id }, find(""))
        assertEquals(models.map { it.id }, find("   "))
        // 只有表情、标点的一段不算要找的字（同终端）：什么都对得上
        assertEquals(models.map { it.id }, find("🙂"))
    }

    @Test
    fun keepLeavesTheOrderAlone() {
        val ids = Search.keep(models, "seek") { listOf(it.name, it.id) }.map { it.id }
        assertEquals(listOf("opencode-go/deepseek-v4.1-flash", "deepseek-reasoner"), ids)
        // 筛并排会把落在词头的挪到前面，只筛的不挪
        val two = listOf("xopusx55y", "claude-opus-5-5")
        assertEquals(listOf("claude-opus-5-5", "xopusx55y"), Search.filter(two, "opus55") { listOf(it) })
        assertEquals(two, Search.keep(two, "opus55") { listOf(it) })
    }

    @Test
    fun theBoxShowsOnlyForLongLists() {
        assertFalse(Search.shown(8))
        assertTrue(Search.shown(9))
    }

    /** 对上的字换成 UTF-16 的区间，挨着的并成一段（帮手一百四十一；终端 `rows.rs` 的 `marked`）。 */
    @Test
    fun marksAreUtf16RangesMergedWhenTheyTouch() {
        // dsflash 对上 deepseek-v4.1-flash 的 d、s（词头的那两个字照终端的打分取）和 flash 整段
        val id = "opencode-go/deepseek-v4.1-flash"
        val marks = Search.marks("dsflash", id)
        assertEquals("flash", id.substring(marks.last().first, marks.last().last + 1))
        assertEquals(7, marks.sumOf { it.last - it.first + 1 })
        // 没在搜、空白、没对上的：没有
        assertEquals(emptyList<IntRange>(), Search.marks("", id))
        assertEquals(emptyList<IntRange>(), Search.marks("   ", id))
        assertEquals(emptyList<IntRange>(), Search.marks("zzz", id))
    }

    @Test
    fun marksCoverWholeEmojiAndChineseCharacters() {
        // 表情是两格：前面的表情不让后面的位置错一格；对上的汉字落在它自己那一格
        val name = "🚀本机 模型🙂"
        val marks = Search.marks("模型", name)
        assertEquals(1, marks.size)
        assertEquals("模型", name.substring(marks[0].first, marks[0].last + 1))
        // 两段落在同一个字段：各自上色
        val two = Search.marks("本 型", name)
        assertEquals(listOf("本", "型"), two.map { name.substring(it.first, it.last + 1) })
        // 对上的是表情后面的字：区间从表情后面开始
        val tail = Search.marks("机", "😀😀本机")
        assertEquals(listOf(5..5), tail)
    }

    @Test
    fun theCountIsTheMatchesWhileFiltering() {
        // 换模型的面板「模型  37」：筛的时候写对上的几个（终端 `/model` 框上边框的数），没在筛的写全部
        assertEquals(37, Search.count(37, 37, ""))
        assertEquals(1, Search.count(37, 1, "dsflash"))
        assertEquals(0, Search.count(37, 0, "没有这个"))
        assertEquals(37, Search.count(37, 37, "  "))
    }
}
