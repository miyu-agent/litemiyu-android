package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.acp.SessionUpdate
import io.github.miyu_agent.litemiyu.acp.WokeNote
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 载入旧会话时重放的回报、压缩和清空（docs/01 第十二、十三节）：样例是核心 ddb3d06 在模拟器上真实的重放
 * （帮手五十四 `h54/walk/replay-session-updates.json`，一行一条 `update`；只把三千个「长」字的填充截成四十个）。
 * 现场那一边是同一次走查里核心发的 `_litemiyu/session/woke`（`h54/walk/transcript-a.txt`）。
 */
class ReplayMarksTest {
    private var now = 9_000_000L

    private fun replay(marks: Boolean = true, lines: List<String> = recorded): List<ChatItem> {
        val t = Transcript { now }
        for (line in lines) {
            now += 10
            Updates.apply(SessionUpdate.parse(JSONObject(line)), t, marks) { now }
        }
        return t.snapshot()
    }

    private val recorded by lazy {
        javaClass.getResourceAsStream("/acp/replay-marks-ddb3d06.jsonl")!!.bufferedReader(Charsets.UTF_8).readLines().filter { it.isNotBlank() }
    }

    private fun List<ChatItem>.indexOfUser(text: String) = indexOfFirst { it is ChatItem.User && it.text == text }

    @Test
    fun reportsReplayAsTheWokeLineNotAsYourWords() {
        val items = replay()
        val users = items.filterIsInstance<ChatItem.User>()
        // 你说的话只有你说的那几句；回报不画成你的气泡，也没有交给模型的原文
        assertEquals(listOf("后台跑一下😴", "派子代理🤖", "太长了📏", "睡三十秒😴"), users.map { it.text }.filterNot { it.startsWith("长") })
        assertTrue(users.none { it.text.contains("后台命令") || it.text.contains("<command-ended") || it.text.contains("<subagent-report") })
        val woke = items.filterIsInstance<ChatItem.Woke>()
        assertEquals(
            listOf(
                listOf("后台命令完成 · 睡三秒😴 · 3s"),
                listOf("后台任务完成 · 查测试🧪 · 20s"),
                listOf("后台命令已停止 · 睡三十秒😴 · 上次退出时已停止"),
            ),
            woke.map { it.lines },
        )
        assertEquals(listOf(listOf("j1"), listOf("j2"), listOf("j3")), woke.map { it.jobs })
    }

    @Test
    fun aWokeTurnHoldsItsAnswerAndFooterAndTheLastOneHasNone() {
        val items = replay()
        val first = items.indexOfFirst { it is ChatItem.Woke }
        // 叫醒的一轮另开一轮：后面是它的回答、它的收尾行（照核心给的这一轮的用量），再后面才是下一句你说的话
        assertTrue(items[first + 1] is ChatItem.Answer)
        val footer = items[first + 2] as ChatItem.Footer
        assertEquals("回报收到📬", footer.answer)
        assertEquals("fake/tiny", footer.usage?.model)
        assertTrue(items[first + 3] is ChatItem.User)
        // 上次退出时已停止：后面没有回答、没有收尾行
        assertTrue(items.last() is ChatItem.Woke)
    }

    @Test
    fun liveAndReplayDrawTheSameWokeRow() {
        // 现场的 started（同一次走查）和重放的那一条走同一段代码，画出来的一行一样（只有 key 照这一份的轮数）
        val live = Transcript { now }
        val note = WokeNote.parse(
            JSONObject("""{"causes":[{"job":"j1","kind":"command","line":"后台命令完成 · 睡三秒😴 · 3s","title":"睡三秒😴"}],"state":"started","turn":8}"""),
        )!!
        live.wokeTurn(WokeLines.lines(note.causes), WokeLines.jobs(note.causes))
        val a = live.snapshot().single() as ChatItem.Woke
        val b = replay().filterIsInstance<ChatItem.Woke>().first()
        assertEquals(a.lines, b.lines)
        assertEquals(a.jobs, b.jobs)
    }

    @Test
    fun aReportThatLandedInsideATurnDoesNotOpenAnother() {
        val items = replay(
            lines = listOf(
                """{"_meta":{"litemiyu":{"turn":3}},"content":{"text":"跑两条🏃","type":"text"},"sessionUpdate":"user_message_chunk"}""",
                """{"content":{"text":"先放一条到后台⏳","type":"text"},"sessionUpdate":"agent_message_chunk"}""",
                """{"_meta":{"litemiyu":{"turn":3,"woke":{"inTurn":true,"causes":[{"job":"j1","kind":"command","line":"后台命令完成 · 睡一秒😴 · 1s","title":"睡一秒😴"}]}}},"content":{"text":"后台命令完成 · 睡一秒😴 · 1s","type":"text"},"sessionUpdate":"user_message_chunk"}""",
                """{"content":{"text":"它做完了✅","type":"text"},"sessionUpdate":"agent_message_chunk"}""",
            ),
        )
        // 现场这种回报只有后台任务列表的通知，正文里不画；重放也不画、不另开一轮：回答接着这一轮
        assertTrue(items.none { it is ChatItem.Woke })
        assertEquals(1, items.count { it is ChatItem.User })
        assertTrue(items.last() is ChatItem.Answer)
    }

    @Test
    fun anOldCoreReportIsAPlainWokeRowWithoutTheRawText() {
        val raw = listOf(
            """{"_meta":{"litemiyu":{"turn":3}},"content":{"text":"后台跑一下😴","type":"text"},"sessionUpdate":"user_message_chunk"}""",
            """{"content":{"text":"做好了✅","type":"text"},"sessionUpdate":"agent_message_chunk"}""",
            """{"_meta":{"litemiyu":{"turn":8}},"content":{"text":"<command-ended job=\"j2\" title=\"睡三十秒😴\" reason=\"aborted\">\n</command-ended>","type":"text"},"sessionUpdate":"user_message_chunk"}""",
            """{"_meta":{"litemiyu":{"turn":9}},"content":{"text":"<subagent-report job=\"j3\" title=\"查测试🧪\" reason=\"done\">\n报告🙂\n</subagent-report>","type":"text"},"sessionUpdate":"user_message_chunk"}""",
            """{"content":{"text":"收到🙂","type":"text"},"sessionUpdate":"agent_message_chunk"}""",
            """{"_meta":{"litemiyu":{"turn":12}},"content":{"text":"<b>不是回报</b> 我说的话😀","type":"text"},"sessionUpdate":"user_message_chunk"}""",
        )
        val items = replay(marks = false, lines = raw)
        // 连着的两条回报只画一行，没有字（界面写「后台任务的回报」）、不能点；原文不出现
        val woke = items.filterIsInstance<ChatItem.Woke>().single()
        assertTrue(woke.lines.isEmpty())
        assertTrue(woke.jobs.isEmpty())
        assertFalse(items.filterIsInstance<ChatItem.User>().any { it.text.contains("command-ended") || it.text.contains("subagent-report") })
        // 不是回报的标签照你说的话画
        assertEquals("<b>不是回报</b> 我说的话😀", items.filterIsInstance<ChatItem.User>().last().text)
        // 新的核心给了标记时不另认原文：没带标记的照你说的话画（核心只给别的会话发来的话这样发）
        val marked = replay(marks = true, lines = raw.take(3))
        assertNull(marked.firstOrNull { it is ChatItem.Woke })
    }

    @Test
    fun exportWritesTheWokeRowsLikeTheTerminal() {
        val items = replay(marks = false, lines = listOf(
            """{"_meta":{"litemiyu":{"turn":8}},"content":{"text":"<command-ended job=\"j2\" title=\"x\" reason=\"aborted\">\n</command-ended>","type":"text"},"sessionUpdate":"user_message_chunk"}""",
        )) + replay().filterIsInstance<ChatItem.Woke>().take(1)
        val md = Export.markdown("标题📝", "s1", items, Export.Options(), Export.Words("你", "回答", "已思考", "失败", "未执行：", report = "后台任务的回报"))
        assertTrue(md, md.contains("● 后台任务的回报\n"))
        assertTrue(md, md.contains("● 后台命令完成 · 睡三秒😴 · 3s\n"))
    }

    @Test
    fun compactAndClearReplayWhereTheyHappenedWithoutFooters() {
        val items = replay()
        val compacted = items.indexOfFirst { it is ChatItem.Notice && it.kind == NoticeKind.COMPACTED && it.text.startsWith("上下文已压缩") }
        val auto = items.indexOfFirst { it is ChatItem.Notice && it.kind == NoticeKind.COMPACTED && it.text.isEmpty() }
        val cleared = items.indexOfFirst { it is ChatItem.Notice && it.kind == NoticeKind.CLEARED }
        assertTrue("$compacted $auto $cleared", compacted > 0 && auto > compacted && cleared > auto)
        // /compact 的那一行：前后的数照核心给的，跟在上一轮的收尾行后面，后面直接是下一句你说的话（不带收尾行）
        val c = items[compacted] as ChatItem.Notice
        assertEquals(6701L to 1813L, c.before to c.after)
        assertTrue(items[compacted - 1] is ChatItem.Footer)
        assertTrue(items[compacted + 1] is ChatItem.User)
        // 自动压缩夹在「太长了📏」那一句和它的回答中间（同现场）
        val tooLong = items.indexOfUser("太长了📏")
        assertEquals(tooLong + 1, auto)
        assertEquals(6626L to 1817L, (items[auto] as ChatItem.Notice).let { it.before to it.after })
        // 清空的那一行后面直接是下一句你说的话；之后的内容从它下面排
        assertTrue(items[cleared + 1] is ChatItem.User)
        assertEquals("睡三十秒😴", (items[cleared + 1] as ChatItem.User).text)
        // 压缩、清空的那几行后面都没有收尾行
        assertTrue(items.withIndex().none { (k, it) -> it is ChatItem.Footer && items[k - 1] is ChatItem.Notice })
    }

    @Test
    fun replayedCompactionLeavesNoProgressBehind() {
        val t = Transcript { now }
        var s = OpenSession()
        for (line in recorded) s = Updates.apply(SessionUpdate.parse(JSONObject(line)), t) { now }?.invoke(s) ?: s
        assertNull(s.compacting)
    }
}
