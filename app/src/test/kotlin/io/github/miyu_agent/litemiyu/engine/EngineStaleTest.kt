package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.acp.FakePeer
import io.github.miyu_agent.litemiyu.acp.Patch
import io.github.miyu_agent.litemiyu.acp.ProviderChange
import io.github.miyu_agent.litemiyu.acp.json
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 改过设置以后开着的会话：核心里开着的会话一直用它打开时读到的配置。写设置成功以后会话记成过期；过期的会话发下一句以前
 * 先 session/close 再 session/resume，再 session/prompt。一轮在跑时不动它；空的会话回到对话页时换新的（backToChat）。
 */
class EngineStaleTest {
    /** 说一句、答完（会话里有内容了）。 */
    private fun EngineHarness.oneTurn(peer: FakePeer, text: String) {
        assertTrue(engine.send(text))
        val prompt = peer.expect("session/prompt")
        peer.update("""{"sessionUpdate":"agent_message_chunk","content":{"type":"text","text":"好的。"}}""")
        peer.result(prompt.get("id"), json("""{"stopReason":"end_turn"}"""))
        awaitOpen("turn done") { !it.running && it.items.isNotEmpty() }
    }

    /** 改一回地址（写设置的扩展方法之一），等它做完。 */
    private fun EngineHarness.changeUrl(peer: FakePeer) {
        engine.settings.update(ProviderChange("custom-2", baseUrl = Patch.Set("http://127.0.0.1:18961/v1")))
        peer.answer(peer.expect("_litemiyu/providers/update"), Walk.record("walk", "providers_update-url"))
        peer.answer(peer.expect("_litemiyu/providers/list"), Walk.record("walk", "providers_list-three"))
        awaitSettings("updated") { it.busy == null && it.note is Note.Updated }
    }

    @Test
    fun afterASettingChangeTheNextMessageClosesAndResumesFirst() = harness { h ->
        run {
            val peer = open()
            oneTurn(peer, "第一句")
            changeUrl(peer)
            // 回到对话页：有内容的会话不换（也还不重接，等发话）。
            engine.backToChat()
            peer.expectNothing()

            assertTrue(engine.send("第二句"))
            val close = peer.expect("session/close")
            assertEquals(EngineHarness.SID, close.getJSONObject("params").getString("sessionId"))
            peer.result(close.get("id"), JSONObject())
            val resume = peer.expect("session/resume")
            assertEquals(EngineHarness.SID, resume.getJSONObject("params").getString("sessionId"))
            assertEquals(EngineHarness.WORK, resume.getJSONObject("params").getString("cwd"))
            peer.result(resume.get("id"), JSONObject().put("configOptions", EngineHarness.OPTIONS))
            val prompt = peer.expect("session/prompt")
            assertEquals("第二句", prompt.getJSONObject("params").getJSONArray("prompt").getJSONObject(0).getString("text"))
            peer.result(prompt.get("id"), json("""{"stopReason":"end_turn"}"""))
            awaitOpen("second done") { !it.running }

            // 重接过了：再说一句直接发。
            assertTrue(engine.send("第三句"))
            peer.expect("session/prompt")
        }
    }

    @Test
    fun aRunningTurnIsNotTouchedAndTheNextMessageReattaches() = harness { h ->
        run {
            val peer = open()
            assertTrue(engine.send("慢慢说"))
            val prompt = peer.expect("session/prompt")
            awaitOpen("running") { it.running }
            changeUrl(peer)
            engine.backToChat()
            // 一轮在跑：不关、不重接。
            peer.expectNothing()
            peer.update("""{"sessionUpdate":"agent_message_chunk","content":{"type":"text","text":"说完了。"}}""")
            peer.result(prompt.get("id"), json("""{"stopReason":"end_turn"}"""))
            awaitOpen("done") { !it.running }
            peer.expectNothing()

            assertTrue(engine.send("下一句"))
            peer.expect("session/close").let { peer.result(it.get("id"), JSONObject()) }
            peer.expect("session/resume").let { peer.result(it.get("id"), JSONObject().put("configOptions", EngineHarness.OPTIONS)) }
            peer.expect("session/prompt")
        }
    }

    @Test
    fun anEmptySessionIsReplacedInsteadOfReattached() = harness { h ->
        run {
            val peer = open()
            changeUrl(peer)
            engine.backToChat()
            peer.expect("session/close").let { peer.result(it.get("id"), JSONObject()) }
            peer.expect("session/delete").let { peer.result(it.get("id"), JSONObject()) }
            val new = peer.expect("session/new")
            peer.result(new.get("id"), JSONObject().put("sessionId", "fresh").put("configOptions", EngineHarness.OPTIONS))
            awaitOpen("fresh") { it.sessionId == "fresh" && it.status == SessionStatus.Open }
            // 新开的会话读的就是新的配置：直接发。
            assertTrue(engine.send("你好"))
            val prompt = peer.expect("session/prompt")
            assertEquals("fresh", prompt.getJSONObject("params").getString("sessionId"))
        }
    }

    @Test
    fun aFailedResumeShowsTheCoreMessageAndTriesAgainNextTime() = harness { h ->
        run {
            val peer = open()
            oneTurn(peer, "第一句")
            changeUrl(peer)
            assertTrue(engine.send("第二句"))
            peer.expect("session/close").let { peer.result(it.get("id"), JSONObject()) }
            val resume = peer.expect("session/resume")
            peer.error(resume.get("id"), -32603, "没有可用的模型：请先配置供应商")
            val s = awaitOpen("failed") { !it.running && it.items.lastOrNull() is ChatItem.Footer }
            val footer = s.items.last() as ChatItem.Footer
            assertEquals(TurnOutcome.Failed("没有可用的模型：请先配置供应商", null), footer.outcome)
            peer.expectNothing()
            assertFalse(engine.open.value.running)

            // 还算过期：下一句再试重接。
            assertTrue(engine.send("第三句"))
            peer.expect("session/close").let { peer.result(it.get("id"), JSONObject()) }
            peer.expect("session/resume").let { peer.result(it.get("id"), JSONObject().put("configOptions", EngineHarness.OPTIONS)) }
            peer.expect("session/prompt")
        }
    }
}
