package io.github.miyu_agent.litemiyu.ui.drawer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** 抽屉的多选（照 miyu-web `tests/select.test.js` 搬，加上进出多选、全选、别处删掉了的）。编号里带中文和表情，只当字比。 */
class PickingTest {
    private val order = listOf("甲", "乙🙂", "丙", "丁🚀", "戊")

    @Test
    fun aTapPicksAndASecondTapUnpicks() {
        // select.test.js：点一项，没勾的勾上，勾了的去掉
        val p = Picking().enter().toggle("甲").toggle("乙🙂")
        assertEquals(setOf("甲", "乙🙂"), p.ids)
        assertEquals(setOf("乙🙂"), p.toggle("甲").ids)
        assertEquals("甲", p.toggle("甲").anchor)
    }

    @Test
    fun aLongPressWhilePickingPicksTheRangeFromTheLastTap() {
        // select.test.js 的 Shift 点：上一次点的和这一次之间（含两头）照列表的先后都勾上
        val a = Picking().enter().toggle("甲").toggle("乙🙂").range(order, "丁🚀")
        assertEquals(setOf("甲", "乙🙂", "丙", "丁🚀"), a.ids)
        assertEquals("丁🚀", a.anchor)
        // 倒着连也一样
        assertEquals(setOf("乙🙂", "丙", "丁🚀"), Picking(true, emptySet(), "丁🚀").range(order, "乙🙂").ids)
        // 上一次点的不在列表里（被搜索筛掉了、没点过）：只勾这一项
        assertEquals(setOf("丙"), Picking(true, emptySet(), "不在表里").range(order, "丙").ids)
        assertEquals(setOf("丙"), Picking().enter().range(order, "丙").ids)
    }

    @Test
    fun theMenuItemEntersWithThatSessionPicked() {
        val p = Picking().enter("丙")
        assertTrue(p.on)
        assertEquals(setOf("丙"), p.ids)
        // 连选从它起
        assertEquals(setOf("丙", "丁🚀", "戊"), p.range(order, "戊").ids)
        // 从「会话」那一行进：一个都没勾
        assertEquals(emptySet<String>(), Picking().enter().ids)
    }

    @Test
    fun selectAllTakesWhatIsListedAndOnlyThat() {
        // 没在搜：全选是整张表
        assertEquals(order.toSet(), Picking().enter("甲").all(order).ids)
        // 在搜：只选搜出来的（miyu-web 全部会话页 this.shown()），原来勾着、没搜出来的不再勾着
        val searched = listOf("乙🙂", "丁🚀")
        assertEquals(searched.toSet(), Picking().enter("戊").all(searched).ids)
    }

    @Test
    fun exitClearsEverything() {
        val p = Picking().enter("甲").toggle("乙🙂").exit()
        assertFalse(p.on)
        assertEquals(emptySet<String>(), p.ids)
        assertEquals(null, p.anchor)
    }

    @Test
    fun sessionsDeletedElsewhereAreNoLongerPicked() {
        val p = Picking().enter("甲").toggle("乙🙂").toggle("丙")
        assertEquals(setOf("甲", "丙"), p.keep(setOf("甲", "丙", "丁🚀")).ids)
        // 都还在的交回原来那一份（不引起重组）
        assertSame(p, p.keep(order.toSet()))
        assertTrue(p.keep(emptySet()).on)
    }
}
