package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.acp.AvailableCommand
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CommandMenuTest {
    private val compact = AvailableCommand("compact", "压缩上下文，只留下摘要 🗜️", "想留下的重点")
    private val clear = AvailableCommand("clear", "清空上下文", null)
    private val restore = AvailableCommand("restore", "恢复撤回的那一轮", null)
    private val all = listOf(compact, clear, restore)

    private fun names(text: String) = CommandMenu.match(text, all)?.map { it.name }

    @Test
    fun opensOnSlashAndFiltersAsYouType() {
        assertEquals(listOf("compact", "clear", "restore"), names("/"))
        assertEquals(listOf("compact", "clear"), names("/c"))
        assertEquals(listOf("clear"), names("/CL"))
        // 名字开头对上的在前，名字里含着的在后
        assertEquals(listOf("restore", "clear"), names("/r"))
    }

    @Test
    fun staysClosedWhenItShould() {
        assertNull("不以「/」开头", names("你好 /c"))
        assertNull("空的", names(""))
        assertNull("在写参数了", names("/compact 只留下中文的部分🙂"))
        assertNull("一条都对不上", names("/画图"))
        assertNull("打全了一条、只对得上它：可以直接发", names("/clear"))
        assertNull("核心没报告命令", CommandMenu.match("/", emptyList()))
        assertNull("换行也算在写别的", names("/c\n第二行"))
    }

    @Test
    fun fillingLeavesRoomForArguments() {
        assertEquals("/compact ", CommandMenu.fill(compact))
        assertEquals("/clear", CommandMenu.fill(clear))
        assertNull("填进去以后列表收起", names(CommandMenu.fill(compact)))
        assertNull(names(CommandMenu.fill(clear)))
    }
}
