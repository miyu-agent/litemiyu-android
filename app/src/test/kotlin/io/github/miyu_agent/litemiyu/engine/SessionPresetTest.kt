package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.acp.SessionInfo
import io.github.miyu_agent.litemiyu.acp.SessionPreset
import io.github.miyu_agent.litemiyu.acp.json
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 会话用的预设（docs/01 第十四节，核心 AD-50）：开会话、载入会话的回答带 `_meta.litemiyu.preset`，「这个会话」面板照它写。
 * 形状照核心 ddb3d06 在模拟器上的真实收发（`h54/walk/transcript-a.txt`、`transcript-b.txt`）。
 */
class SessionPresetTest {
    private val other = SessionInfo("01a23800-0000-7000-8000-000000000002", EngineHarness.WORK, "只读的会话📖", "2026-12-04T01:58:00Z")

    @Test
    fun theAnswerCarriesThePresetAsTheTerminalNamesIt() {
        val loaded = JSONObject(
            """{"_meta":{"litemiyu":{"preset":{"id":"full","name":"全部功能","state":"same"}}},"configOptions":[]}""",
        )
        assertEquals(SessionPreset("full", "全部功能", "same"), SessionPreset.of(loaded))
        // 配置里改过的：名字核心已经带上说明，照原样写
        val changed = JSONObject("""{"_meta":{"litemiyu":{"preset":{"id":"只读📖","name":"只读📖（已修改）","state":"changed"}}}}""")
        assertEquals("只读📖（已修改）", SessionPreset.of(changed)!!.name)
        // 旧的核心、应急模式不带：不写这一项
        assertNull(SessionPreset.of(JSONObject("""{"configOptions":[]}""")))
    }

    @Test
    fun newAndLoadedSessionsKeepTheirOwnPreset() = EngineHarness().use { h ->
        with(h) {
            newSessionMeta = json("""{"litemiyu":{"preset":{"id":"full","name":"全部功能","state":"same"}}}""")
            val peer = open()
            assertEquals("全部功能", awaitOpen("preset") { it.preset != null }.preset!!.name)
            assertTrue(engine.switchTo(other))
            // 离开的空会话关掉、删掉（先后不定），再载入另一个：它的回答带它自己的预设
            while (true) {
                val m = peer.next()
                when (m.optString("method")) {
                    "session/load" -> {
                        peer.result(
                            m.get("id"),
                            JSONObject().put("configOptions", EngineHarness.OPTIONS)
                                .put("_meta", json("""{"litemiyu":{"preset":{"id":"只读📖","name":"只读📖（已删除）","state":"gone"}}}""")),
                        )
                        break
                    }
                    "session/list" -> peer.result(m.get("id"), JSONObject().put("sessions", sessionList))
                    else -> peer.result(m.get("id"), JSONObject())
                }
            }
            val s = awaitOpen("loaded") { it.sessionId == other.sessionId && it.status == SessionStatus.Open }
            assertEquals(SessionPreset("只读📖", "只读📖（已删除）", "gone"), s.preset)
        }
    }
}
