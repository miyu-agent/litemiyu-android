package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.acp.SessionInfo
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 载入会话不成时留在那个会话上、写原因、自动再试、能点重试（照终端 lm2-ui app/unread.rs）。 */
class EngineLoadFailTest {
    private val other = SessionInfo("01a23800-0000-7000-8000-0000000000aa", EngineHarness.WORK, "读不了的会话📁", null)

    private fun EngineHarness.leaveEmpty(peer: io.github.miyu_agent.litemiyu.acp.FakePeer) {
        peer.expect("session/close").let { peer.result(it.get("id"), JSONObject()) }
        peer.expect("session/delete").let { peer.result(it.get("id"), JSONObject()) }
    }

    @Test
    fun aSessionThatCannotBeReadRightNowStaysAndIsRetried() = harness { h ->
        run {
            val peer = open()
            assertTrue(engine.switchTo(other))
            leaveEmpty(peer)
            val load = peer.expect("session/load")
            peer.error(load.get("id"), -32603, "读日志出错：打开的文件太多")
            val s = awaitOpen("load failed") { it.status is SessionStatus.LoadFailed }
            // 留在那个会话上（不悄悄开新会话），写核心的话，到点自动再试
            assertEquals(other.sessionId, s.sessionId)
            val f = s.status as SessionStatus.LoadFailed
            assertEquals("读日志出错：打开的文件太多", f.detail)
            assertNotNull(f.retryAt)
            assertTrue(!engine.send("这时发不出去"))
            val again = await("retried", seconds = 8, read = { peer.poll(100) }) { it != null }!!
            val m = JSONObject(again)
            assertEquals("session/load", m.getString("method"))
            peer.result(m.get("id"), JSONObject().put("configOptions", EngineHarness.OPTIONS))
            awaitOpen("loaded") { it.status == SessionStatus.Open && it.sessionId == other.sessionId && !it.replaying }
        }
    }

    @Test
    fun aMissingSessionIsNotRetriedByItselfButCanBeRetriedByHand() = harness { h ->
        run {
            val peer = open()
            assertTrue(engine.switchTo(other))
            leaveEmpty(peer)
            peer.error(peer.expect("session/load").get("id"), -32002, "没有这个会话")
            val f = awaitOpen("missing") { it.status is SessionStatus.LoadFailed }.status as SessionStatus.LoadFailed
            assertTrue(f.missing)
            assertNull(f.retryAt)
            peer.expectNothing(600)
            engine.retryLoad()
            peer.result(peer.expect("session/load").get("id"), JSONObject().put("configOptions", EngineHarness.OPTIONS))
            awaitOpen("loaded") { it.status == SessionStatus.Open && it.sessionId == other.sessionId }
        }
    }
}
