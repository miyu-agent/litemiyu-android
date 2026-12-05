package io.github.miyu_agent.litemiyu.ui.chat

import org.junit.Assert.assertEquals
import org.junit.Test

class DockLedgerTest {
    @Test
    fun `每一样吃掉的只在它自己收的时候垫回`() {
        val l = DockLedger()
        val running = "运行状态行"; val freeze = "被系统暂停了 7 分钟"
        // 发出去那一下：运行状态行长出来 84，吃掉 84
        l.report(running, 0); l.step()
        l.report(running, 84)
        assertEquals(0, l.eat(84, l.step()))
        l.still(running)
        // 提示条长出来 67，吃掉 67
        l.report(freeze, 0); l.step()
        l.report(freeze, 67)
        assertEquals(0, l.eat(67, l.step()))
        l.still(freeze)
        // 点掉提示条：只垫回它的 67，运行状态行的 84 不跟着垫回（原来一本账，正文停高 84）
        l.report(freeze, 67); l.step()
        l.report(freeze, 10)
        val d = l.step()
        assertEquals(57, l.owed(d))
        assertEquals(57, l.repay(d))
        l.report(freeze, 0)
        assertEquals(10, l.repay(l.step()))
        assertEquals(84, l.total())
    }

    @Test
    fun `分不出是谁长的（输入框多了一行）交回去，几样一起长的照各长多少分`() {
        val l = DockLedger()
        assertEquals(69, l.eat(69, emptyMap()))
        l.report("甲", 0); l.report("乙", 0); l.step()
        l.report("甲", 30); l.report("乙", 10)
        assertEquals(0, l.eat(20, l.step()))
        assertEquals(20, l.total())
        l.forgetAte()
        assertEquals(0, l.total())
    }
}
