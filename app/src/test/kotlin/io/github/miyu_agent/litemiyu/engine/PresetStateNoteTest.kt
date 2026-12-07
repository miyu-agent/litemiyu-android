package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.acp.SessionPreset
import io.github.miyu_agent.litemiyu.acp.json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 会话钉着的预设在设置里被改了、被删了（`_litemiyu/session/preset/state`，docs/01 第二十九节第 7 小节）：「这个会话」里预设那一行换成核心给的（名字带
 * 「（已修改）」「（已删除）」），正文里不画东西。报文照核心 05aa234 的约定（`h125/contract-changes.md`）。
 */
class PresetStateNoteTest {
    @Test
    fun thePinnedPresetChangedOrGoneOnlyChangesThePanelLine() = harness { h ->
        run {
            extraCaps = mapOf("presets" to 3)
            newSessionMeta = json("""{"litemiyu":{"preset":{"id":"写代码💻","name":"写代码💻","state":"same"}}}""")
            val peer = open()
            awaitOpen("pinned") { it.preset?.id == "写代码💻" }
            peer.notification("_litemiyu/session/preset/state", json("""{"sessionId":"${EngineHarness.SID}","preset":{"id":"写代码💻","name":"写代码💻（已修改）","state":"changed"}}"""))
            assertEquals(SessionPreset("写代码💻", "写代码💻（已修改）", "changed"), awaitOpen("changed") { it.preset?.state == "changed" }.preset)
            peer.notification("_litemiyu/session/preset/state", json("""{"sessionId":"${EngineHarness.SID}","preset":{"id":"写代码💻","name":"写代码💻（已删除）","state":"gone"}}"""))
            val s = awaitOpen("gone") { it.preset?.state == "gone" }
            assertEquals("写代码💻（已删除）", s.preset?.name)
            // 正文里不画东西（不是换了预设的那一条）
            assertTrue(s.items.none { it is ChatItem.Notice })
            // 别的会话的、形状不对的不理
            peer.notification("_litemiyu/session/preset/state", json("""{"sessionId":"别的会话","preset":{"id":"x","name":"x","state":"gone"}}"""))
            peer.notification("_litemiyu/session/preset/state", json("""{"sessionId":"${EngineHarness.SID}"}"""))
            Thread.sleep(200)
            assertEquals("写代码💻（已删除）", engine.open.value.preset?.name)
        }
    }
}
