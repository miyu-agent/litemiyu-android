package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.acp.AvailableCommand
import io.github.miyu_agent.litemiyu.acp.json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 一轮在跑时当场开循环（docs/01 第三十一节，核心 AD-85，能力号 `loop` = 3）：`_litemiyu/session/loop/start` 当场回 `{said, notice}`，
 * 你敲的那一句当场进正文、回执照 `/loop` 的回执弹；正好这一轮完了（`not_running`）照闲着的做法发；读不懂、用不了弹核心的话；
 * 这一轮没有下一次请求时核心接着开的叫醒的一轮 `causes` 是空的，不画打头那一行。旧的核心（`loop` < 3）照排着的话排着。
 */
class EngineLoopStartTest {
    private val sid = EngineHarness.SID
    private val loopCmd = listOf(AvailableCommand("loop", "循环执行", "[[<间隔>] <要说的话> | off]"))

    @Test
    fun whileATurnRunsTheLoopStartsAtOnce() = harness { _ ->
        extraCaps = mapOf("loop" to 3)
        val peer = open()
        assertTrue(engine.loopStartsNow)
        val notes = Recorder(engine._jobNotes)
        assertTrue(engine.send("看看 /storage/emulated/0/LiteMiyu/projects/demo 的部署🚀"))
        val p = peer.expect("session/prompt")
        peer.update("""{"content":{"text":"先看一眼部署📦","type":"text"},"sessionUpdate":"agent_message_chunk"}""")
        awaitOpen("running") { it.running && it.items.any { i -> i is ChatItem.Answer } }
        engine.startLoopNow(sid, "/loop 5m 看看 CI 🚀")
        val start = peer.expect("_litemiyu/session/loop/start")
        assertEquals(sid, start.getJSONObject("params").getString("sessionId"))
        assertEquals("5m 看看 CI 🚀", start.getJSONObject("params").getString("words"))
        peer.notification("_litemiyu/session/loop", json("""{"loop":{"kind":"loop","prompt":"看看 CI 🚀","pace":"fixed","every":300,"next":1796376000000,"held":false,"count":1},"sessionId":"$sid"}"""))
        peer.result(start.get("id"), json("""{"said":"已开始循环：每 5m · 看看 CI 🚀","notice":{"command":"loop","result":"started","pace":"fixed","every":300}}"""))
        assertEquals(JobNote.Said("已开始循环：每 5m · 看看 CI 🚀"), notes.next())
        // 你敲的那一句当场进正文、接在这一轮已经出的后面；这一轮照跑，没有排着的
        val s = awaitOpen("typed") { it.items.lastOrNull() is ChatItem.User }
        assertEquals("/loop 5m 看看 CI 🚀", (s.items.last() as ChatItem.User).text)
        assertTrue(s.running)
        assertTrue(engine.queue.value.items.isEmpty())
        // 这一轮接着出的接在它后面，收尾一次
        peer.update("""{"content":{"text":"部署正常✅","type":"text"},"sessionUpdate":"agent_message_chunk"}""")
        peer.result(p.get("id"), json("""{"stopReason":"end_turn"}"""))
        val done = awaitOpen("done") { !it.running }
        assertEquals(1, done.items.count { it is ChatItem.Footer })
        assertTrue(done.items.last() is ChatItem.Footer)
        // 没有下一次请求的：核心接着开叫醒的一轮，原因是空的，不画打头那一行
        peer.notification("_litemiyu/session/woke", json("""{"sessionId":"$sid","state":"started","turn":4,"causes":[]}"""))
        awaitOpen("woke") { it.running }
        assertFalse(engine.open.value.items.any { it is ChatItem.Woke })
        peer.update("""{"content":{"text":"CI 过了🟢","type":"text"},"sessionUpdate":"agent_message_chunk"}""")
        peer.notification("_litemiyu/session/woke", json("""{"sessionId":"$sid","state":"ended","turn":4,"stopReason":"end_turn"}"""))
        val after = awaitOpen("woke done") { !it.running && it.items.count { i -> i is ChatItem.Footer } == 2 }
        assertFalse(after.items.any { it is ChatItem.Woke })
        // 不是 session/prompt
        peer.expectNothing()
    }

    @Test
    fun ifTheTurnJustEndedItIsSentAsUsual() = harness { _ ->
        extraCaps = mapOf("loop" to 3)
        val peer = open()
        assertTrue(engine.send("看看部署🚀"))
        val p = peer.expect("session/prompt")
        awaitOpen("running") { it.running }
        engine.startLoopNow(sid, "/loop 看看 CI 🚀")
        val start = peer.expect("_litemiyu/session/loop/start")
        // 这一轮在核心那头刚好完了：先到 prompt 的回答，再回 not_running
        peer.result(p.get("id"), json("""{"stopReason":"end_turn"}"""))
        awaitOpen("ended") { !it.running }
        peer.error(start.get("id"), -32600, "这个会话现在没有在跑的一轮", json("""{"reason":"not_running"}"""))
        val again = peer.expect("session/prompt")
        assertEquals("/loop 看看 CI 🚀", again.getJSONObject("params").getJSONArray("prompt").getJSONObject(0).getString("text"))
    }

    @Test
    fun aSessionWithoutLoopsSaysTheCoresWords() = harness { _ ->
        extraCaps = mapOf("loop" to 3)
        val peer = open()
        val notes = Recorder(engine._jobNotes)
        assertTrue(engine.send("看看部署🚀"))
        peer.expect("session/prompt")
        awaitOpen("running") { it.running }
        engine.startLoopNow(sid, "/loop 看看 CI 🚀")
        val start = peer.expect("_litemiyu/session/loop/start")
        peer.error(start.get("id"), -32600, "这个会话用不了循环", json("""{"reason":"loop_unavailable"}"""))
        assertEquals(JobNote.Failed("这个会话用不了循环"), notes.next())
        assertFalse(engine.open.value.items.any { it is ChatItem.User && it.text.startsWith("/loop") })
        assertTrue(engine.queue.value.items.isEmpty())
        peer.expectNothing()
    }

    @Test
    fun onlyACoreWithLoop3StartsAtOnce() {
        // 在跑时：loop ≥ 3 当场开，旧的照排着；停的那一句照旧当场停；没在跑的照常交；/compact、/clear 照旧拒
        assertEquals(CoreLine.START_LOOP, SlashCommands.coreLine("/loop 5m 看看 CI 🚀", loopCmd, running = true, loopStopsNow = true, loopStartsNow = true))
        assertEquals(CoreLine.START_LOOP, SlashCommands.coreLine("/loop", loopCmd, running = true, loopStopsNow = true, loopStartsNow = true))
        assertEquals(CoreLine.SEND, SlashCommands.coreLine("/loop 5m 看看 CI 🚀", loopCmd, running = true, loopStopsNow = true, loopStartsNow = false))
        assertEquals(CoreLine.STOP_LOOP, SlashCommands.coreLine("/loop off", loopCmd, running = true, loopStopsNow = true, loopStartsNow = true))
        assertEquals(CoreLine.SEND, SlashCommands.coreLine("/loop 5m 看看 CI 🚀", loopCmd, running = false, loopStopsNow = true, loopStartsNow = true))
    }

    @Test
    fun anOldCoreKeepsQueueing() = harness { _ ->
        extraCaps = mapOf("loop" to 2)
        open()
        assertFalse(engine.loopStartsNow)
    }
}
