package io.github.miyu_agent.litemiyu.engine

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 会话里换模型同时成为以后新会话的默认（照终端 lm2-ui app/models.rs）；换思考程度只管这个会话（app/effort.rs）。 */
class EngineModelDefaultTest {
    @Test
    fun choosingAModelAlsoMakesItTheDefaultForNewSessionsButEffortDoesNot() = harness { h ->
        run {
            val peer = open()
            engine.setOption("model", "custom/m2")
            val set = peer.expect("session/set_config_option")
            assertEquals("custom/m2", set.getJSONObject("params").getString("value"))
            peer.result(set.get("id"), JSONObject().put("configOptions", EngineHarness.OPTIONS))
            val def = peer.expect("_litemiyu/models/default")
            assertEquals("custom/m2", def.getJSONObject("params").getString("chat"))
            peer.result(def.get("id"), JSONObject().put("chat", "custom/m2"))
            peer.expect("_litemiyu/providers/list").let { peer.result(it.get("id"), JSONObject().put("providers", JSONArray())) }
            // 换了模型不算写过设置：开着的会话不用重接（下一句话直接发 prompt，不先 close/resume）
            assertTrue(engine.send("换了模型以后说一句🙂"))
            peer.expect("session/prompt")
            // 思考程度只管这个会话
            engine.setOption("effort", "high")
            peer.result(peer.expect("session/set_config_option").get("id"), JSONObject().put("configOptions", EngineHarness.OPTIONS))
            peer.expectNothing()
        }
    }
}
