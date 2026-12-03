package io.github.miyu_agent.litemiyu.ui.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/** 时间线收起那一行的一格不折行（[unbroken]）：空格换成不断行的空格，每两个字之间夹一个 WORD JOINER，表情不被拆开。 */
class UnbrokenTest {
    private val wj = '⁠'

    @Test
    fun keepsEachCellOnOneLine() {
        assertEquals("3${wj} ${wj}e${wj}r${wj}r", unbroken("3 err"))
        assertEquals("5${wj} ${wj}次${wj}思${wj}考", unbroken("5 次思考"))
        val emoji = unbroken("改🙂")
        assertEquals("改${wj}🙂", emoji)
        assertFalse(emoji.contains(' '))
        assertEquals("", unbroken(""))
    }
}
