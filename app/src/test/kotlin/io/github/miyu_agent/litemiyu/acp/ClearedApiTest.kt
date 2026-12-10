package io.github.miyu_agent.litemiyu.acp

import io.github.miyu_agent.litemiyu.acp.AcpHarness.Companion.acpTest
import kotlinx.coroutines.async
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 删一家、删一个模型时核心连带清掉的配置键（`cleared`，docs/01 第三十三节）、握手的能力号 `cleared`：假对端回的是核心 e83b205 的抄录（[WalkDp1]）；
 * 旧核心（db049de 以前，回 `{}`、不带 `cleared`）的同一路照旧。
 */
class ClearedApiTest {
    private val h = AcpHarness()
    private val api get() = h.client.settings

    @After
    fun tearDown() = h.close()

    private fun replay(method: String, tag: String) {
        val m = h.expect(method)
        h.peer.result(m.getLong("id"), WalkDp1.response(tag).get("result"))
    }

    @Test
    fun theHandshakeSaysTheCoreClears() {
        val caps = AgentCapabilities.parse(WalkDp1.response("initialize").getJSONObject("result").getJSONObject("agentCapabilities"))
        assertEquals(1, caps.clearedVersion)
        // 旧核心（没有这一格）
        val old = AgentCapabilities.parse(Walk296.models("initialize").getJSONObject("result").getJSONObject("agentCapabilities"))
        assertNull(old.clearedVersion)
    }

    @Test
    fun removingAProviderReadsWhatWasCleared() = acpTest {
        val got = async { api.remove("fake", forgetKey = true) }
        replay("_litemiyu/providers/remove", "remove-fake")
        assertEquals(listOf("models.chat", "models.vision", "models.flagship"), got.await())
        // 旧核心、什么都没清的：{}
        val old = async { api.remove("relay", forgetKey = false) }
        val m = h.expect("_litemiyu/providers/remove")
        h.peer.result(m.getLong("id"), json("{}"))
        assertTrue(old.await().isEmpty())
    }

    @Test
    fun removingAModelKeepsTheProviderAndReadsWhatWasCleared() = acpTest {
        val got = async { api.removeModel("relay", "r2") }
        replay("_litemiyu/models/remove", "remove-r2")
        val r = got.await()
        assertEquals("relay", r.provider.id)
        assertFalse(r.provider.models.any { it.id == "r2" })
        assertEquals(listOf("models.vision"), r.cleared)
        // 删一个没人用的：不带 cleared
        val unused = async { api.removeModel("relay", "没人用") }
        replay("_litemiyu/models/remove", "remove-unused")
        val u = unused.await()
        assertTrue(u.cleared.isEmpty())
        assertEquals(listOf("r1😀"), u.provider.models.map { it.id })
    }
}
