package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.acp.FakePeer
import io.github.miyu_agent.litemiyu.acp.json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 刚发就打断、「准备……」的步骤、核心自己开的一轮、重试的进度（docs/01「核心经 ACP 补报的几样」，docs/02 第十二节）。
 * 通知的形状照帮手四十在模拟器上存下的真实收发（`h40/walk/1-prep-*`、`2-woke-*`、`3-retry-*`）。
 */
class EngineTurnNotesTest {
    private val sid = EngineHarness.SID

    private fun FakePeer.woke(state: String, extra: String) =
        notification("_litemiyu/session/woke", json("""{"sessionId":"$sid","state":"$state",$extra}"""))

    private fun FakePeer.retry(body: String) = notification("_litemiyu/session/retry", json("""{"sessionId":"$sid",$body}"""))

    private fun FakePeer.say(text: String) = notification(
        "session/update",
        json("""{"sessionId":"$sid","update":{"sessionUpdate":"agent_message_chunk","content":{"type":"text","text":"$text"}}}"""),
    )

    private fun steps(s: OpenSession, live: ChatItem?) =
        (s.items + listOfNotNull(live)).filterIsInstance<ChatItem.Steps>().lastOrNull()?.steps.orEmpty()

    @Test
    fun stoppingBeforeAnyOutputTakesTheTurnBackAndReturnsTheWords() = harness { _ ->
        val peer = open()
        val backs = Recorder(engine._takenBack)
        assertTrue(engine.send("刚发就后悔😅 PATH=/data/local/tmp/lma/h41/work"))
        val p = peer.expect("session/prompt")
        awaitOpen("running") { it.running }
        engine.cancel()
        peer.expect("session/cancel")
        peer.result(p.get("id"), json("""{"stopReason":"cancelled","_meta":{"litemiyu":{"turn":3}}}"""))
        val undo = peer.expect("_litemiyu/session/undo")
        assertEquals(3, undo.getJSONObject("params").getInt("turn"))
        peer.result(undo.get("id"), json("""{"prompt":[{"type":"text","text":"刚发就后悔😅 PATH=/data/local/tmp/lma/h41/work"}],"turns":[3],"undid":{"clears":0,"compactions":0,"jobs":0}}"""))
        assertEquals("刚发就后悔😅 PATH=/data/local/tmp/lma/h41/work", backs.next().text)
        // 正文里不留那一句，也没有「已中断」
        val s = awaitOpen("gone") { !it.reverting && it.items.isEmpty() }
        assertFalse(s.running)
    }

    @Test
    fun stoppingAfterOutputKeepsTheTurnAsInterrupted() = harness { _ ->
        val peer = open()
        assertTrue(engine.send("写长一点📚"))
        val p = peer.expect("session/prompt")
        peer.say("第一段🍎")
        awaitOpen("said") { it.running && it.items.isNotEmpty() }
        await("output", read = { engine.live.value.toString() + engine.open.value.items }) { it.contains("第一段🍎") }
        engine.cancel()
        peer.expect("session/cancel")
        peer.result(p.get("id"), json("""{"stopReason":"cancelled","_meta":{"litemiyu":{"turn":3}}}"""))
        val s = awaitOpen("ended") { !it.running }
        assertEquals(TurnOutcome.Cancelled, (s.items.last() as ChatItem.Footer).outcome)
        peer.expectNothing()
    }

    @Test
    fun preparingTurnsIntoTheRealStepInPlace() = harness { _ ->
        val peer = open()
        assertTrue(engine.send("写一个大文件📄"))
        val p = peer.expect("session/prompt")
        peer.update("""{"_meta":{"litemiyu":{"preparing":true}},"kind":"edit","name":"write","sessionUpdate":"tool_call","status":"pending","title":"准备写入","toolCallId":"2/~1.0"}""")
        val prep = await("preparing", read = { steps(engine.open.value, engine.live.value) }) { it.size == 1 }.single()
        assertTrue(prep.preparing)
        assertEquals(StepStatus.PENDING, prep.status)
        // 收起那一行不算还在准备的那一步
        assertEquals(0, Tally.of(listOf(prep), 0).doers)
        peer.update("""{"_meta":{"litemiyu":{"preparing":false}},"kind":"edit","name":"write","sessionUpdate":"tool_call_update","status":"in_progress","title":"写入 大文件📄.txt","toolCallId":"2/~1.0","rawInput":{"file_path":"/data/local/tmp/lma/h40/work/大文件📄.txt"},"locations":[{"path":"/data/local/tmp/lma/h40/work/大文件📄.txt"}]}""")
        val real = await("real", read = { steps(engine.open.value, engine.live.value) }) { it.singleOrNull()?.preparing == false }.single()
        assertEquals("2/~1.0", real.id)
        assertEquals(StepStatus.RUNNING, real.status)
        assertEquals("/data/local/tmp/lma/h40/work/大文件📄.txt", real.path)
        peer.update("""{"sessionUpdate":"tool_call_update","status":"completed","toolCallId":"2/~1.0"}""")
        peer.result(p.get("id"), json("""{"stopReason":"end_turn","_meta":{"litemiyu":{"turn":2}}}"""))
        val s = awaitOpen("done") { !it.running }
        assertEquals(1, s.items.filterIsInstance<ChatItem.Steps>().sumOf { it.steps.size })
    }

    @Test
    fun discardedPreparingLeavesNoRowAndRetryShowsOnThePulse() = harness { _ ->
        val peer = open()
        assertTrue(engine.send("断流的那一次🌊"))
        val p = peer.expect("session/prompt")
        peer.update("""{"_meta":{"litemiyu":{"preparing":true}},"kind":"edit","name":"write","sessionUpdate":"tool_call","status":"pending","title":"准备写入","toolCallId":"7/~1.0"}""")
        await("preparing", read = { steps(engine.open.value, engine.live.value) }) { it.size == 1 }
        peer.retry(""""attempt":1,"class":"retryable","limit":8,"line":"重试 1/8：响应流中途断开","state":"waiting","waitMs":1000""")
        peer.update("""{"_meta":{"litemiyu":{"discarded":true,"preparing":false}},"sessionUpdate":"tool_call_update","status":"failed","toolCallId":"7/~1.0"}""")
        val s = awaitOpen("retrying") { it.retry != null && it.items.none { i -> i is ChatItem.Steps } }
        assertEquals(RetryState(1, 8, "响应流中途断开", s.retry!!.due, "重试 1/8：响应流中途断开"), s.retry)
        peer.retry(""""state":"resumed"""")
        awaitOpen("resumed") { it.retry == null }
        peer.say("好了✅")
        peer.result(p.get("id"), json("""{"stopReason":"end_turn","_meta":{"litemiyu":{"turn":7}}}"""))
        awaitOpen("done") { !it.running }
    }

    @Test
    fun retryThreeTimesThenSuccess() = harness { _ ->
        val peer = open()
        assertTrue(engine.send("限流三次🚦"))
        val p = peer.expect("session/prompt")
        for (k in 1..3) {
            peer.retry(""""attempt":$k,"class":"rate_limited","limit":8,"line":"重试 $k/8：HTTP 429: 慢一点😵 rate limited","state":"waiting","status":429,"waitMs":1000""")
            val r = awaitOpen("retry $k") { it.retry?.attempt == k }.retry!!
            assertEquals("HTTP 429: 慢一点😵 rate limited", r.message)
        }
        peer.retry(""""state":"resumed"""")
        peer.say("终于好了🎉")
        awaitOpen("resumed") { it.retry == null }
        peer.result(p.get("id"), json("""{"stopReason":"end_turn","_meta":{"litemiyu":{"turn":2}}}"""))
        assertEquals(TurnOutcome.Done, (awaitOpen("done") { !it.running }.items.last() as ChatItem.Footer).outcome)
    }

    @Test
    fun retryUntilGivingUpEndsAsAFailedTurn() = harness { _ ->
        val peer = open()
        assertTrue(engine.send("一直限流⛔"))
        val p = peer.expect("session/prompt")
        peer.retry(""""attempt":8,"class":"rate_limited","limit":8,"line":"Retry 8/8: HTTP 429: slow down","state":"waiting","status":429,"waitMs":4000""")
        assertEquals("HTTP 429: slow down", awaitOpen("8") { it.retry != null }.retry!!.message)
        peer.retry(""""state":"gave_up"""")
        awaitOpen("gave up") { it.retry == null }
        peer.error(p.get("id"), -32603, "HTTP 429: 慢一点😵 rate limited", json("""{"_meta":{"litemiyu":{"turn":5}},"class":"rate_limited"}"""))
        val s = awaitOpen("failed") { !it.running }
        assertEquals(TurnOutcome.Failed("HTTP 429: 慢一点😵 rate limited", "rate_limited"), (s.items.last() as ChatItem.Footer).outcome)
        assertEquals(5L, s.items.filterIsInstance<ChatItem.User>().single().turn)
        assertNull(s.retry)
    }

    @Test
    fun wokeTurnStartsAndEndsLikeAnyTurnAndWordsWait() = harness { _ ->
        val peer = open()
        peer.woke("started", """"turn":7,"causes":[{"job":"j1","kind":"command","line":"后台命令完成 · 睡三秒😴 · 3s","title":"睡三秒😴"}]""")
        var s = awaitOpen("woke") { it.running }
        assertEquals(listOf("后台命令完成 · 睡三秒😴 · 3s"), (s.items.single() as ChatItem.Woke).lines)
        assertTrue(engine.activity.value[sid]!!.running)
        // 这一轮里说的话照应用的规矩排着，不当场发
        assertTrue(engine.send("插一句🙂 在忙吗"))
        peer.say("后台的活做完了🎉")
        peer.expectNothing()
        peer.woke("ended", """"turn":7,"stopReason":"end_turn"""")
        // 结束以后接着发排着的那一句
        val p = peer.expect("session/prompt")
        assertEquals("插一句🙂 在忙吗", p.getJSONObject("params").getJSONArray("prompt").getJSONObject(0).getString("text"))
        s = awaitOpen("next") { it.items.any { i -> i is ChatItem.User } }
        val footer = s.items.filterIsInstance<ChatItem.Footer>().single()
        assertEquals(TurnOutcome.Done, footer.outcome)
        assertEquals("后台的活做完了🎉", footer.answer)
        peer.result(p.get("id"), json("""{"stopReason":"end_turn","_meta":{"litemiyu":{"turn":10}}}"""))
        awaitOpen("done") { !it.running }
    }

    @Test
    fun wokeTurnCanBeStoppedAndIsNotTakenBack() = harness { _ ->
        val peer = open()
        peer.woke("started", """"turn":18,"causes":[{"job":"j2","kind":"command","line":"后台命令完成 · 睡三秒😴 · 3s","title":"睡三秒😴"}]""")
        awaitOpen("woke") { it.running }
        engine.cancel()
        assertEquals(sid, peer.expect("session/cancel").getJSONObject("params").getString("sessionId"))
        peer.woke("ended", """"turn":18,"stopReason":"cancelled"""")
        val s = awaitOpen("stopped") { !it.running }
        assertEquals(TurnOutcome.Cancelled, (s.items.last() as ChatItem.Footer).outcome)
        peer.expectNothing()
    }

    @Test
    fun wokeTurnInASessionNotLookedAtMarksIt() = harness { _ ->
        val peer = open()
        val other = "01a23800-0000-7000-8000-00000000000c"
        peer.notification("_litemiyu/session/woke", json("""{"sessionId":"$other","state":"started","turn":4,"causes":[{"job":"j1","kind":"agent","line":"子代理交回报告 · 查资料🔍 · 12s","title":"查资料🔍"}]}"""))
        await("other running", read = { engine.activity.value[other] }) { it?.running == true }
        assertFalse(engine.open.value.running)
        peer.notification("_litemiyu/session/woke", json("""{"sessionId":"$other","state":"ended","turn":4,"stopReason":"end_turn"}"""))
        await("other done", read = { engine.activity.value[other] }) { it?.running != true && it?.unseen == Unseen.DONE }
        assertTrue(engine.open.value.items.isEmpty())
    }

    /**
     * 一次回答超过 8 MiB（核心主线 CAP-1，到 a04aa01 起）：不是 stopReason，是一轮出错。形状照帮手七十八存下的真实收发
     * （`h78/runs/cap-n1` 第 16 行：`-32603`、`data.class` 是 `other`、带 `turn`）。应用照已有的「一轮出错」显示：话原样给人看，
     * 不当成附件的问题；停之前流出来的字留着。
     */
    @Test
    fun replyOverTheSizeCapEndsAsAFailedTurnAndKeepsWhatCame() = harness { _ ->
        val peer = open()
        assertTrue(engine.send("说很多很多😀"))
        val p = peer.expect("session/prompt")
        peer.say("中aaaa很长的一段🍎")
        peer.say("接着的一段📚")
        await("output", read = { engine.live.value.toString() + engine.open.value.items }) { it.contains("接着的一段📚") }
        val cap = "一次回复的内容超过 8 MiB，已停止读取"
        peer.error(p.get("id"), -32603, cap, json("""{"_meta":{"litemiyu":{"turn":2}},"class":"other"}"""))
        val s = awaitOpen("failed") { !it.running }
        val footer = s.items.last() as ChatItem.Footer
        assertEquals(TurnOutcome.Failed(cap, "other"), footer.outcome)
        assertNull(AttachProblem.of(cap, "other"))
        assertNull(AttachProblem.of("A reply's content is over 8 MiB; reading stopped", "other"))
        assertEquals(2L, s.items.filterIsInstance<ChatItem.User>().single().turn)
        val shown = s.items.filterIsInstance<ChatItem.Answer>().joinToString("") { it.block.toString() } + footer.answer
        assertTrue(shown, shown.contains("中aaaa很长的一段🍎") && shown.contains("接着的一段📚"))
    }

    @Test
    fun retryLineWithoutTheUsualHeadStaysWhole() {
        assertEquals("HTTP 500: boom 💥", retryMessage("重试 3/8：HTTP 500: boom 💥"))
        assertEquals("stream cut", retryMessage("Retry 2/5: stream cut"))
        assertEquals("别的写法", retryMessage("别的写法"))
    }
}
