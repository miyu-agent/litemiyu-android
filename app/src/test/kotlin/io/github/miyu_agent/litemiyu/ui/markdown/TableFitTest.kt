package io.github.miyu_agent.litemiyu.ui.markdown

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

/** 表格的列宽：铺得下不滚、放不下在格子里折行（真机上两列六行的中文表第二列被裁掉一截，帮手九十一）。 */
class TableFitTest {
    @Test
    fun fitsAsIsWhenThereIsRoom() {
        assertArrayEquals(intArrayOf(200, 300), TableFit.widths(intArrayOf(200, 300), intArrayOf(120, 120), 984))
    }

    @Test
    fun sharesTheRoomWhenTooWide() {
        // 「项目 | 经验值」：第一列 470、第二列封顶 720，这一栏 984
        val w = TableFit.widths(intArrayOf(470, 720), intArrayOf(156, 156), 984)
        assertEquals(984, w.sum())
        assertEquals(true, w[0] >= 156 && w[1] >= 156)
        // 第二列想要的多，分到的也多
        assertEquals(true, w[1] > w[0])
    }

    @Test
    fun scrollsOnlyWhenEvenTheLeastDoesNotFit() {
        val natural = IntArray(8) { 400 }
        val least = IntArray(8) { 156 }
        assertArrayEquals(least, TableFit.widths(natural, least, 984))
    }

    @Test
    fun aNarrowColumnKeepsItsOwnWidth() {
        // 一列只有一个数（比最窄的还窄）：照它自己的宽，不撑到最窄
        val w = TableFit.widths(intArrayOf(60, 900, 900), intArrayOf(156, 156, 156), 984)
        assertEquals(60, w[0])
        assertEquals(984, w.sum())
    }
}
