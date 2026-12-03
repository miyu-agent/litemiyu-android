package io.github.miyu_agent.litemiyu.acp

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 用量明细：模拟器上核心真实发出来的 usage_update（帮手十九抄的，test/resources/acp/usage-updates-emu.jsonl）逐条解析。 */
class UsageRecordedTest {
    private val updates: List<SessionUpdate.UsageUpdate> by lazy {
        val text = checkNotNull(javaClass.getResourceAsStream("/acp/usage-updates-emu.jsonl")).bufferedReader(Charsets.UTF_8).readText()
        text.lines().filter { it.isNotBlank() }.map { SessionUpdate.parse(JSONObject(it)) as SessionUpdate.UsageUpdate }
    }

    @Test
    fun everyRecordedUpdateParses() {
        assertEquals(8, updates.size)
        // 会话刚开好：累计是空的、没有花费、上下文 0。
        val first = updates[0].meta!!.session!!
        assertEquals(emptyList<String>(), first.parts)
        assertEquals(ContextUsage(0, 6000, null, null), first.context)
        assertNull(updates[0].meta!!.turn)
    }

    @Test
    fun theTurnLineAndTheSessionLine() {
        val u = updates[1]
        val t = u.meta!!.turn!!
        assertEquals(listOf("12:48", "fake/m1", "3.1s", "2.2k(C0%)"), t.parts)
        assertEquals("fake/m1", t.model)
        assertEquals(listOf(2000L, 200L), listOf(t.input, t.output))
        val s = u.meta.session!!
        assertEquals(listOf("Σ2.4k(C0%)", "$0.00"), s.parts)
        // 圆环用核心的 context.used（终端的算法），不是协议自带的 used。
        assertEquals(110L, s.context!!.used)
        assertEquals(4026L, u.used)
    }

    @Test
    fun compactingStateAndANullCompactionLine() {
        val c = updates[2].meta!!.session!!.context!!
        assertEquals(ContextState.COMPACTING, c.state)
        assertNull(c.compactionLine)
    }
}
