package io.github.miyu_agent.litemiyu.ui.chat

import org.junit.Assert.assertEquals
import org.junit.Test

class DockRowsTest {
    private fun keys(rows: List<DockRows.Row<String>>) = rows.map { (if (it.visible) "" else "-") + it.key + (if (it.enter) "+" else "") }

    private fun merge(prev: List<DockRows.Row<String>>, now: List<String>, enter: Boolean = true) =
        DockRows.merge(prev, now, { it }, enter)

    @Test
    fun firstLayoutDoesNotGrowRows() {
        assertEquals(listOf("排着的第一句😀", "第二句 🍎"), keys(merge(emptyList(), listOf("排着的第一句😀", "第二句 🍎"), enter = false)))
    }

    @Test
    fun aRowThatWentAwayStaysWhereItWasUntilItFolds() {
        val a = merge(emptyList(), listOf("甲😀", "乙", "丙"), enter = false)
        val b = merge(a, listOf("甲😀", "丙"))
        assertEquals(listOf("甲😀", "-乙", "丙"), keys(b))
        // 最后一行没了：留在最后
        val c = merge(b, listOf("甲😀"))
        assertEquals(listOf("甲😀", "-乙", "-丙"), keys(c))
        // 全没了
        assertEquals(listOf("-甲😀", "-乙", "-丙"), keys(merge(c, emptyList())))
    }

    @Test
    fun newRowsGrowInPlace() {
        val a = merge(emptyList(), listOf("甲😀"), enter = false)
        assertEquals(listOf("甲😀", "乙+"), keys(merge(a, listOf("甲😀", "乙"))))
        assertEquals(listOf("零+", "甲😀"), keys(merge(a, listOf("零", "甲😀"))))
    }

    @Test
    fun aFoldingRowThatComesBackIsShownAgain() {
        val a = merge(emptyList(), listOf("甲😀", "乙"), enter = false)
        val b = merge(a, listOf("甲😀"))
        assertEquals(listOf("甲😀", "乙"), keys(merge(b, listOf("甲😀", "乙"))))
    }

    @Test
    fun firstOneSentLeavesTheRestInOrder() {
        // 排着的第一句发出去、同一刻又排了一句：第一句在收，后面照先后
        val a = merge(emptyList(), listOf("一", "二 PATH=/data/local/tmp/lma/h79/work"), enter = false)
        assertEquals(listOf("-一", "二 PATH=/data/local/tmp/lma/h79/work", "三🎉+"), keys(merge(a, listOf("二 PATH=/data/local/tmp/lma/h79/work", "三🎉"))))
    }

    @Test
    fun goneRemovesOnlyAFoldedRow() {
        val rows = DockRows<String>()
        rows.update(listOf("甲😀", "乙"), { it })
        rows.update(listOf("甲😀"), { it })
        rows.gone("甲😀")
        assertEquals(listOf("甲😀", "-乙"), keys(rows.update(listOf("甲😀"), { it })))
        rows.gone("乙")
        assertEquals(listOf("甲😀"), keys(rows.update(listOf("甲😀"), { it })))
    }
}
