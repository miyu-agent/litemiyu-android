package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.acp.SessionUpdate
import io.github.miyu_agent.litemiyu.acp.turnTag
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 核心 027f0ce 的载入（AD-104、AD-105）：整份载入、分段载入都报经命令调的工具的卡片（同现场），叫醒的一轮被停下时排着的那一句照一句被
 * 停下的话写进会话、载入时照普通的一句重放（后面没有回答）。报文的形状照核心 `cli/acp/replay/resume.rs`、`pages/resumed/tests/inner.rs`：
 * 每条带 `_meta.litemiyu.turn`，内层卡片紧跟在外层那一步后面，不带时刻。
 */
class ReplayInnerTest {
    private val clock = { 1_796_831_000_000L }

    private fun meta(turn: Int) = """"_meta":{"litemiyu":{"turn":$turn}}"""
    private fun user(turn: Int, text: String) = """{${meta(turn)},"sessionUpdate":"user_message_chunk","content":{"type":"text","text":"$text"}}"""
    private fun said(turn: Int, text: String) = """{${meta(turn)},"sessionUpdate":"agent_message_chunk","content":{"type":"text","text":"$text"}}"""

    /** 第 [turn] 轮：一条只调工具的命令（补丁、子代理），说一句。 */
    private fun toolTurn(turn: Int, line: Int): List<String> = listOf(
        user(turn, "第${turn}轮：改个文件🙂"),
        """{${meta(turn)},"sessionUpdate":"tool_call","toolCallId":"$line/call_1","title":"写个文件✍️","name":"shell","kind":"execute","status":"in_progress","rawInput":{"command":"\"${'$'}LITEMIYU_BIN\" tool apply_patch < p.diff; \"${'$'}LITEMIYU_BIN\" tool agent 数文件 --description 数文件🧮","description":"写个文件✍️"}}""",
        """{${meta(turn)},"sessionUpdate":"tool_call_update","toolCallId":"$line/call_1","status":"completed","content":[{"type":"content","content":{"type":"text","text":"Done.\n已派出：j$turn"}}]}""",
        """{${meta(turn)},"sessionUpdate":"tool_call","toolCallId":"$line/call_1.i1","title":"应用补丁","name":"apply_patch","kind":"edit","status":"in_progress","rawInput":{"patch":"*** Begin Patch\n*** Add File: n$turn.md\n+第一行\n*** End Patch"},"locations":[{"path":"/w/n$turn.md"}],"content":[{"type":"diff","path":"/w/n$turn.md","oldText":null,"newText":"第一行\n"}]}""",
        """{${meta(turn)},"sessionUpdate":"tool_call_update","toolCallId":"$line/call_1.i1","status":"completed"}""",
        """{${meta(turn)},"sessionUpdate":"tool_call","toolCallId":"$line/call_1.i2","title":"子代理","name":"subagent","kind":"other","status":"in_progress","rawInput":{"prompt":"数文件","description":"数文件🧮"}}""",
        """{${meta(turn)},"sessionUpdate":"tool_call_update","toolCallId":"$line/call_1.i2","status":"completed","content":[{"type":"content","content":{"type":"text","text":"已派出：j$turn"}}]}""",
        said(turn, "第${turn}轮做好了✅"),
    )

    /** 四轮：第 1、2、4 轮调工具；第 3 轮是叫醒的一轮被停下时排着的那一句（只有你的话，后面没有回答）。 */
    private val all: List<List<String>> = listOf(
        toolTurn(1, 1),
        toolTurn(2, 9),
        listOf(user(3, "排着的那一句⏸")),
        toolTurn(4, 20),
    )

    private fun parse(lines: List<String>) = lines.map { SessionUpdate.parse(JSONObject(it)) }

    private fun whole(): List<ChatItem> {
        val t = Transcript(clock)
        for (u in parse(all.flatten())) Updates.apply(u, t, true, {}, clock)
        return t.snapshot()
    }

    /** 分段：最近一轮先载入，再一轮一轮接在前面（同 [PagedReplayTest]）。 */
    private fun paged(): List<ChatItem> {
        val t = Transcript(clock)
        t.coreKeys = true
        for (u in parse(all.last())) {
            u.turnTag()?.let { t.tag = it }
            Updates.apply(u, t, true, {}, clock)
        }
        t.tag = null
        for (page in all.dropLast(1).asReversed()) t.prepend(replayPage(parse(page), true, clock))
        return t.snapshot()
    }

    private fun shape(items: List<ChatItem>): List<String> = items.map {
        it.toString().replace(Regex("key=[^,)]*"), "key=")
    }

    @Test
    fun innerCardsLoadTheSameWholeOrInPages() {
        val w = whole()
        val p = paged()
        assertEquals(shape(w).joinToString("\n"), shape(p).joinToString("\n"))
        assertEquals("key 不重", p.size, p.map { it.key }.toSet().size)
        val shells = w.filterIsInstance<ChatItem.Steps>().flatMap { it.steps }
        assertEquals(3, shells.size)
        for (s in shells) {
            assertEquals(listOf("apply_patch", "subagent"), s.inner.map { it.tool })
            assertEquals(InnerLook.CALLS, InnerLook.of(s))
        }
    }

    @Test
    fun theQueuedSentenceOfAStoppedWokenTurnIsAPlainSentence() {
        val w = whole()
        val users = w.filterIsInstance<ChatItem.User>()
        assertEquals(listOf("第1轮：改个文件🙂", "第2轮：改个文件🙂", "排着的那一句⏸", "第4轮：改个文件🙂"), users.map { it.text })
        // 它后面直接是下一句：没有回答，不并进下一句
        val at = w.indexOfFirst { it is ChatItem.User && it.text == "排着的那一句⏸" }
        assertTrue(w[at + 1] is ChatItem.User)
        assertEquals(users.map { it.text }, paged().filterIsInstance<ChatItem.User>().map { it.text })
    }
}
