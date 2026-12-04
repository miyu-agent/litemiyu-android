package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.acp.LoopState
import io.github.miyu_agent.litemiyu.acp.SessionUpdate
import io.github.miyu_agent.litemiyu.acp.WokeNote
import io.github.miyu_agent.litemiyu.acp.json
import io.github.miyu_agent.litemiyu.platform.WorkNote
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId

/**
 * 循环（`/loop`）和定时触发（docs/01 第二十节，docs/02 第二十三节）：状态通知、回执、到点那一行、重放、会话列表的标记、前台服务。
 * 形状照帮手七十二在模拟器上对着真核心 494ffaa 存下的收发（`h72/walk/fin-loop/transcript-a.txt`、`transcript-b.txt`）。
 */
class LoopTest {
    private val sid = EngineHarness.SID
    private val zone = ZoneId.of("Asia/Shanghai")

    private fun loopNote(loop: String) = """{"loop":$loop,"sessionId":"$sid"}"""
    private val fixed = """{"auto":false,"count":1,"every":60,"held":false,"id":"t1","next":1796403660600,"pace":"fixed","prompt":"看看 CI 有没有过 🚀"}"""

    @Test
    fun theStateNotificationParses() {
        val l = LoopState.parse(json(fixed))!!
        assertEquals(LoopState("t1", "fixed", 60, "看看 CI 有没有过 🚀", false, 1796403660600, false, 1), l)
        val auto = LoopState.parse(json("""{"auto":true,"count":1,"held":false,"id":"t3","pace":"dynamic","prompt":"No new instructions. Continue on your own judgment, then schedule the next round or stop."}"""))!!
        assertTrue(auto.auto)
        assertNull(auto.next)
        // 光打 /loop 开的：出厂的英文不给人看
        assertNull(LoopView.prompt(auto))
        assertEquals(LoopView.Pace.ByAi, LoopView.pace(auto))
        val once = LoopState.parse(json("""{"auto":false,"count":0,"held":false,"id":"t2","next":1796403879593,"pace":"once","prompt":"十分钟后看看日志🧾"}"""))!!
        assertTrue(once.once)
        assertEquals(LoopView.Pace.Once, LoopView.pace(once))
        assertNull(LoopState.parse(null))
    }

    @Test
    fun theTagReadsLikeTheTerminal() {
        // 1796403660600 是 2026-12-05 01:01:00.600（上海）
        val l = LoopState.parse(json(fixed))!!
        val now = 1796403600000L
        assertEquals(LoopView.Tag.At("01:01"), LoopView.tag(l, now, zone))
        // 不是今天的写上日期
        assertEquals(LoopView.Tag.At("12-06 01:01"), LoopView.tag(l.copy(next = l.next!! + 86_400_000), now, zone))
        assertEquals(LoopView.Tag.Held, LoopView.tag(l.copy(held = true), now, zone))
        assertEquals(LoopView.Tag.Mark, LoopView.tag(l.copy(next = null, pace = "dynamic"), now, zone))
        assertEquals(60_600L, LoopView.left(l, now))
        assertNull(LoopView.left(l.copy(held = true), now))
        assertEquals(LoopView.Pace.Every(1, LoopView.Unit.MINUTES), LoopView.pace(l))
        assertEquals(LoopView.Pace.Every(90, LoopView.Unit.MINUTES), LoopView.every(5400))
        assertEquals(LoopView.Pace.Every(2, LoopView.Unit.HOURS), LoopView.every(7200))
        assertEquals(LoopView.Pace.Every(1, LoopView.Unit.DAYS), LoopView.every(86_400))
        assertEquals(LoopView.Pace.Every(61, LoopView.Unit.SECONDS), LoopView.every(61))
        assertTrue(LoopView.untilMidnight(now, zone) in 1..86_400_000)
    }

    @Test
    fun onlyTheStopWordsAreCommands() {
        assertTrue(LoopWords.isOff("/loop off"))
        assertTrue(LoopWords.isOff("  /loop STOP "))
        assertTrue(LoopWords.isOff("/loop clear"))
        assertFalse(LoopWords.isOff("/loop off 一下这个🙂"))
        assertFalse(LoopWords.isOff("/loop 5m 看看 CI 有没有过 🚀"))
        assertFalse(LoopWords.isOff("/loop"))
        assertTrue(LoopWords.isLoop("/loop"))
        assertFalse(LoopWords.isLoop("/looping 什么"))
    }

    @Test
    fun theTimerLineIsShortAndOpensToTheFullText() {
        val note = WokeNote.parse(json("""{"causes":[{"job":"t1","kind":"timer","line":"循环 · 看看 CI 有没有过 🚀 第二行","title":"看看 CI 有没有过 🚀\n第二行"}],
            "sessionId":"$sid","state":"started","turn":6}"""))!!
        // 循环不在后台面板里：点了不开后台面板
        assertEquals(listOf<String?>(null), WokeLines.jobs(note.causes))
        assertEquals(listOf<String?>("循环 · 看看 CI 有没有过 🚀\n第二行"), WokeLines.fulls(note.causes))
        // 光打 /loop 开的：那一行不带原话，不能点开
        val auto = WokeNote.parse(json("""{"causes":[{"job":"t3","kind":"timer","line":"循环 · 由 AI 自己决定","title":"No new instructions. Continue on your own judgment, then schedule the next round or stop."}],
            "sessionId":"$sid","state":"started","turn":9}"""))!!
        assertEquals(listOf<String?>(null), WokeLines.fulls(auto.causes))
        // 后台命令的照旧
        val cmd = WokeNote.parse(json("""{"causes":[{"job":"j1","kind":"command","line":"后台命令完成 · 睡三秒😴 · 3s","title":"睡三秒😴"}],"sessionId":"$sid","state":"started","turn":3}"""))!!
        assertEquals(listOf<String?>(null), WokeLines.fulls(cmd.causes))
        assertEquals(listOf<String?>("j1"), WokeLines.jobs(cmd.causes))
    }

    @Test
    fun theReplayDrawsTheTypedLineAndTheTimerTurnAndTheClosedNote() {
        val t = Transcript { 0L }
        val said = mutableListOf<String>()
        fun put(u: String) = Updates.apply(SessionUpdate.parse(json(u)), t, true, { said += it }) { 0L }
        put("""{"_meta":{"litemiyu":{"turn":3}},"content":{"text":"/loop 1m 看看 CI 有没有过 🚀","type":"text"},"sessionUpdate":"user_message_chunk"}""")
        put("""{"content":{"text":"收到🙂","type":"text"},"sessionUpdate":"agent_message_chunk"}""")
        put("""{"_meta":{"litemiyu":{"turn":13,"woke":{"causes":[{"job":"t1","kind":"timer","line":"循环 · 看看 CI 有没有过 🚀","title":"看看 CI 有没有过 🚀"}]}}},"content":{"text":"循环 · 看看 CI 有没有过 🚀","type":"text"},"sessionUpdate":"user_message_chunk"}""")
        put("""{"content":{"text":"收到🙂 第二次","type":"text"},"sessionUpdate":"agent_message_chunk"}""")
        put("""{"_meta":{"litemiyu":{"notice":{"command":"loop","result":"closed"}}},"content":{"text":"上次关闭窗口时循环和定时触发已停止，输入 /loop 可以重新开始循环","type":"text"},"sessionUpdate":"agent_message_chunk"}""")
        val items = t.snapshot()
        assertEquals("/loop 1m 看看 CI 有没有过 🚀", (items[0] as ChatItem.User).text)
        val w = items.filterIsInstance<ChatItem.Woke>().single()
        assertEquals(listOf("循环 · 看看 CI 有没有过 🚀"), w.lines)
        val n = items.filterIsInstance<ChatItem.Notice>().single()
        assertEquals("上次关闭窗口时循环和定时触发已停止，输入 /loop 可以重新开始循环", n.text)
        assertEquals(NoticeKind.INFO, n.kind)
        // 重放不弹回执
        assertTrue(said.isEmpty())
    }

    @Test
    fun aLiveStartKeepsYourLineAndPopsTheReceipt() {
        val t = Transcript { 0L }
        val said = mutableListOf<String>()
        t.userMessage("/loop 1m 看看 CI 有没有过 🚀", live = true)
        Updates.apply(
            SessionUpdate.parse(json("""{"_meta":{"litemiyu":{"notice":{"command":"loop","every":60,"pace":"fixed","result":"started"}}},"content":{"text":"已开始循环：每 1m · 看看 CI 有没有过 🚀","type":"text"},"sessionUpdate":"agent_message_chunk"}""")),
            t, true, { said += it },
        ) { 0L }
        t.messageChunk("收到🙂 看看 CI 有没有过 🚀")
        t.finishTurn(TurnOutcome.Done, "fake/m1")
        val items = t.snapshot()
        assertEquals("/loop 1m 看看 CI 有没有过 🚀", (items[0] as ChatItem.User).text)
        assertTrue(items.none { it is ChatItem.Notice })
        assertTrue(items.last() is ChatItem.Footer)
        assertEquals(listOf("已开始循环：每 1m · 看看 CI 有没有过 🚀"), said)
    }

    @Test
    fun aBadLoopLineIsTakenBackLikeACommand() {
        val t = Transcript { 0L }
        val said = mutableListOf<String>()
        t.userMessage("你好🙂", live = true)
        t.messageChunk("好的")
        t.finishTurn(TurnOutcome.Done, "fake/m1")
        t.userMessage("/loop 5m", live = true)
        Updates.apply(
            SessionUpdate.parse(json("""{"_meta":{"litemiyu":{"notice":{"command":"loop","result":"bad_params"}}},"content":{"text":"没有执行：命令的参数不正确","type":"text"},"sessionUpdate":"agent_message_chunk"}""")),
            t, true, { said += it },
        ) { 0L }
        t.finishTurn(TurnOutcome.Done, "fake/m1")
        val items = t.snapshot()
        // 读不懂的那一句收掉、不加收尾行，前面那一轮原样
        assertTrue(items.none { it is ChatItem.User && it.text.startsWith("/loop") })
        assertEquals(1, items.count { it is ChatItem.Footer })
        assertEquals(listOf("没有执行：命令的参数不正确"), said)
    }

    @Test
    fun stopIsACommandTurnWithNothingLeftBehind() {
        val t = Transcript { 0L }
        t.userMessage("/loop off", live = true, command = true)
        Updates.apply(
            SessionUpdate.parse(json("""{"_meta":{"litemiyu":{"notice":{"command":"loop","result":"stopped"}}},"content":{"text":"已停止此会话的循环和定时触发。","type":"text"},"sessionUpdate":"agent_message_chunk"}""")),
            t, true, {},
        ) { 0L }
        t.finishTurn(TurnOutcome.Done, null)
        assertTrue(t.snapshot().isEmpty())
    }

    @Test
    fun theEngineKeepsTheLoopOnTheSessionAndTheMarks() = harness { _ ->
        extraCaps = mapOf("loop" to 1)
        val peer = open()
        peer.notification("_litemiyu/session/loop", json(loopNote(fixed)))
        val s = awaitOpen("loop") { it.loop != null }
        assertEquals("t1", s.loop!!.id)
        val a = await("mark", read = { engine.activity.value[sid] }) { it?.looping == true }!!
        assertEquals(1796403660600, a.loopNext)
        // 开着循环不算「在忙」（不拿唤醒锁），但前台服务留着、通知上写着
        assertFalse(a.busy)
        assertEquals(WorkNote(0, null, sid, turn = false, loops = 1, looping = true), WorkNote.of(engine.activity.value))
        peer.notification("_litemiyu/session/loop", json(loopNote("null")))
        awaitOpen("gone") { it.loop == null }
        await("quiet", read = { engine.activity.value[sid] }) { it == null }
        assertNull(WorkNote.of(engine.activity.value))
    }

    @Test
    fun stoppingSendsLoopOffAndShowsNoLineOfYours() = harness { _ ->
        extraCaps = mapOf("loop" to 1)
        val peer = open()
        peer.update("""{"availableCommands":[{"description":"压缩上下文","input":{"hint":"对摘要的要求（可以不写）"},"name":"compact"},{"description":"清空上下文","name":"clear"},
            {"description":"循环执行","input":{"hint":"[[<间隔>] <要说的话> | off]"},"name":"loop"}],"sessionUpdate":"available_commands_update"}""")
        peer.notification("_litemiyu/session/loop", json(loopNote(fixed)))
        awaitOpen("loop") { it.loop != null && it.commands.any { c -> c.name == "loop" } }
        engine.stopLoop(sid)
        val p = peer.expect("session/prompt")
        assertEquals("/loop off", p.getJSONObject("params").getJSONArray("prompt").getJSONObject(0).getString("text"))
        peer.notification("_litemiyu/session/loop", json(loopNote("null")))
        peer.update("""{"_meta":{"litemiyu":{"notice":{"command":"loop","result":"stopped"}}},"content":{"text":"已停止此会话的循环和定时触发。","type":"text"},"sessionUpdate":"agent_message_chunk"}""")
        peer.result(p.get("id"), json("""{"stopReason":"end_turn"}"""))
        val s = awaitOpen("stopped") { it.loop == null && !it.running }
        assertTrue(s.items.isEmpty())
    }

    @Test
    fun aCoreThatStopsAtOnceIsAskedDirectlyWhileATurnRuns() = harness { _ ->
        // 核心能力号 2：「停止循环」走 _litemiyu/session/loop/stop，当场办，在跑的这一轮不停、不排一句 /loop off（帮手七十六，约定草稿）
        extraCaps = mapOf("loop" to 2)
        val peer = open()
        peer.notification("_litemiyu/session/loop", json(loopNote(fixed)))
        awaitOpen("loop") { it.loop != null }
        assertTrue(engine.loopStopsNow)
        val notes = Recorder(engine._jobNotes)
        assertTrue(engine.send("看看 /storage/emulated/0/LiteMiyu/projects/demo 的部署🚀"))
        val p = peer.expect("session/prompt")
        awaitOpen("running") { it.running }
        engine.stopLoop(sid)
        val stop = peer.expect("_litemiyu/session/loop/stop")
        assertEquals(sid, stop.getJSONObject("params").getString("sessionId"))
        peer.notification("_litemiyu/session/loop", json(loopNote("null")))
        peer.result(stop.get("id"), json("""{"stopped":true,"said":"已停止此会话的循环和定时触发。"}"""))
        assertEquals(JobNote.Said("已停止此会话的循环和定时触发。"), notes.next())
        val s = awaitOpen("stopped") { it.loop == null }
        // 这一轮照常在跑，没有排着的 /loop off
        assertTrue(s.running)
        assertTrue(engine.queue.value.items.isEmpty())
        peer.update("""{"content":{"text":"看过了，部署正常✅","type":"text"},"sessionUpdate":"agent_message_chunk"}""")
        peer.result(p.get("id"), json("""{"stopReason":"end_turn"}"""))
        awaitOpen("done") { !it.running }
        // 本来没有的：核心回 stopped=false 和它的话，照样弹
        peer.notification("_litemiyu/session/loop", json(loopNote(fixed)))
        awaitOpen("again") { it.loop != null }
        engine.stopLoop(sid)
        val none = peer.expect("_litemiyu/session/loop/stop")
        peer.result(none.get("id"), json("""{"stopped":false,"said":"此会话没有循环。"}"""))
        assertEquals(JobNote.Said("此会话没有循环。"), notes.next())
    }

    @Test
    fun anOldCoreStillGetsLoopOffAndTheAfterTurnLine() = harness { _ ->
        extraCaps = mapOf("loop" to 1)
        open()
        assertFalse(engine.loopStopsNow)
    }
}
