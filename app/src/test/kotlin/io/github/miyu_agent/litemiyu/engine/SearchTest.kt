package io.github.miyu_agent.litemiyu.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 搜索的筛法（docs/02 第七节第 9 条）：中文、大小写、几个词次序不限、空的结果、空的输入。 */
class SearchTest {
    private data class M(val name: String, val id: String)

    private val models = listOf(
        M("DeepSeek V4.1 Flash", "deepseek-v4.1-flash"),
        M("DeepSeek Reasoner", "deepseek-reasoner"),
        M("GPT-4o mini", "gpt-4o-mini"),
        M("通义千问 Max", "qwen-max"),
        M("模型二🙂", "m2"),
    )

    private fun find(q: String) = Search.filter(models, q) { listOf(it.name, it.id) }.map { it.id }

    @Test
    fun caseDoesNotMatter() {
        assertEquals(listOf("deepseek-v4.1-flash", "deepseek-reasoner"), find("DEEPSEEK"))
        assertEquals(listOf("gpt-4o-mini"), find("gPt"))
    }

    @Test
    fun severalWordsInAnyOrder() {
        assertEquals(listOf("deepseek-v4.1-flash"), find("flash deepseek"))
        assertEquals(listOf("deepseek-v4.1-flash"), find("  deepseek   4.1 "))
        // 一个名字里要有全部的词：显示名和编号各算各的。
        assertEquals(emptyList<String>(), find("reasoner flash"))
    }

    @Test
    fun chineseAndEmoji() {
        assertEquals(listOf("qwen-max"), find("千问"))
        assertEquals(listOf("qwen-max"), find("max 通义"))
        assertEquals(listOf("m2"), find("🙂"))
    }

    @Test
    fun nothingMatchesAndEmptyQuery() {
        assertEquals(emptyList<String>(), find("claude"))
        assertEquals(models.map { it.id }, find(""))
        assertEquals(models.map { it.id }, find("   "))
    }

    @Test
    fun theBoxShowsOnlyForLongLists() {
        assertFalse(Search.shown(8))
        assertTrue(Search.shown(9))
        assertTrue(Search.matches("任何", emptyList()))
    }
}
