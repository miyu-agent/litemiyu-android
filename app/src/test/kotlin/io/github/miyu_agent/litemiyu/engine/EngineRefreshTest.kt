package io.github.miyu_agent.litemiyu.engine

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 进「供应商和模型」页、打开换模型的面板时在后台调 `_litemiyu/providers/refresh`（docs/01「模型的资料从哪来」）：一家一家来、
 * 失败不提示、不占「忙」；面板那一路回来以后重取会话的配置项。
 */
class EngineRefreshTest {
    @Test
    fun settingsPageRefreshesEveryProviderOneByOneQuietly() = harness { h ->
        run {
            val peer = open(Walk.result("walk", "providers_list-three"))
            h.engine.settings.refreshQuietly()
            peer.answer(peer.expect("_litemiyu/providers/list"), Walk.record("walk", "providers_list-three"))
            val ids = ArrayList<String>()
            // 第一家失败：不提示，接着下一家；成了的重读一次列表。
            val first = peer.expect("_litemiyu/providers/refresh")
            ids += first.getJSONObject("params").getString("id")
            peer.expectNothing()
            peer.answer(first, Walk.record("walk", "providers_refresh-fail"))
            for (i in 0 until 2) {
                val r = peer.expect("_litemiyu/providers/refresh")
                ids += r.getJSONObject("params").getString("id")
                assertNull(h.engine.settings.state.value.busy)
                peer.answer(r, Walk.record("walk", "providers_refresh-ok"))
                peer.answer(peer.expect("_litemiyu/providers/list"), Walk.record("walk", "providers_list-three"))
            }
            assertEquals(listOf("custom", "custom-2", "custom-3"), ids)
            peer.expectNothing()
            val s = h.engine.settings.state.value
            assertNull(s.note)
            assertNull(s.busy)
        }
    }

    @Test
    fun modelSheetRefreshesTheSessionsProviderThenReloadsTheOptions() = harness { h ->
        run {
            val peer = open()
            h.engine.refreshModelFacts()
            val r = peer.expect("_litemiyu/providers/refresh")
            assertEquals("custom", r.getJSONObject("params").getString("id"))
            peer.answer(r, Walk.record("walk", "providers_refresh-ok"))
            peer.answer(peer.expect("_litemiyu/providers/list"), Walk.record("walk", "providers_list-three"))
            val setRequest = peer.expect("session/set_config_option")
            val set = setRequest.getJSONObject("params")
            assertEquals("model", set.getString("configId"))
            assertEquals("custom/m1", set.getString("value"))
            val more = JSONArray(
                """[{"id":"model","name":"Model","category":"model","type":"select","currentValue":"custom/m1",
                    "options":[{"value":"custom/m1","name":"模型一 🧠","description":"custom"},{"value":"custom/m2","name":"m2","description":"custom"}]}]""",
            )
            peer.result(setRequest.get("id"), JSONObject().put("configOptions", more))
            val s = awaitOpen("options") { it.model?.options?.size == 2 }
            assertEquals("模型一 🧠", s.model!!.options[0].name)

            // 失败了不提示，也不重取配置项。
            h.engine.refreshModelFacts()
            peer.answer(peer.expect("_litemiyu/providers/refresh"), Walk.record("walk", "providers_refresh-fail"))
            peer.expectNothing()
            assertNull(h.engine.open.value.error)
            assertNull(h.engine.settings.state.value.note)
        }
    }

    @Test
    fun providerOfTakesThePartBeforeTheFirstSlash() {
        assertEquals("magpie", providerOf("magpie/opencode-go/deepseek-v4.1-flash"))
        assertNull(providerOf("no-slash"))
        assertNull(providerOf("/m"))
    }
}
