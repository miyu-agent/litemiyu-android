package io.github.miyu_agent.litemiyu.acp

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 用量明细（docs/01「用量明细」）：测试数据照约定里的例子造。 */
class UsageMetaTest {
    private val turnExample = """{"turn": {
      "parts": ["19:46", "deepseek/deepseek-v4.1-flash", "16.9s", "13.9k(C68%)", "101 tok/s"],
      "startedAt": "2026-12-03T19:46:02+08:00", "model": "deepseek/deepseek-v4.1-flash", "seconds": 16.9,
      "input": 13900, "output": 1700, "cacheRead": 9450, "cacheWrite": 0, "tokensPerSecond": 101
    }}"""
    private val sessionExample = """{"session": {
      "parts": ["Σ29.7k(C80%)", "$0.00212"],
      "context": {"used": 5100, "window": 1000000, "compactionLine": 85, "state": null},
      "total": 29700, "input": 27100, "output": 1500, "cacheRead": 21700, "cacheWrite": 0, "cost": "$0.00212"
    }}"""

    private fun update(meta: String?) = SessionUpdate.parse(
        JSONObject("""{"sessionUpdate":"usage_update","used":5100,"size":1000000""" +
            (meta?.let { ""","_meta":{"litemiyu":$it}""" } ?: "") + "}"),
    ) as SessionUpdate.UsageUpdate

    @Test
    fun turnAndSessionFromTheContractExamples() {
        val both = JSONObject(turnExample).put("session", JSONObject(sessionExample).getJSONObject("session")).toString()
        val u = update(both)
        assertEquals(5100L, u.used)
        val t = u.meta!!.turn!!
        assertEquals(listOf("19:46", "deepseek/deepseek-v4.1-flash", "16.9s", "13.9k(C68%)", "101 tok/s"), t.parts)
        assertEquals("deepseek/deepseek-v4.1-flash", t.model)
        assertEquals(16.9, t.seconds!!, 1e-9)
        assertEquals(listOf(13900L, 1700L, 9450L, 0L), listOf(t.input, t.output, t.cacheRead, t.cacheWrite))
        assertEquals(101.0, t.tokensPerSecond!!, 1e-9)
        val s = u.meta.session!!
        assertEquals(listOf("Σ29.7k(C80%)", "$0.00212"), s.parts)
        assertEquals(ContextUsage(5100, 1000000, 85, null), s.context)
        assertEquals(listOf(29700L, 27100L, 1500L, 21700L, 0L), listOf(s.total, s.input, s.output, s.cacheRead, s.cacheWrite))
        assertEquals("$0.00212", s.cost)
    }

    @Test
    fun sessionOnlyAndContextStates() {
        val u = update(sessionExample.replace("\"state\": null", "\"state\": \"compacting\""))
        assertNull(u.meta!!.turn)
        assertEquals(ContextState.COMPACTING, u.meta.session!!.context!!.state)
        assertEquals(ContextState.OVER, ContextState.of("over"))
        assertEquals(ContextState.FAILED, ContextState.of("failed"))
        assertEquals(ContextState.OTHER, ContextState.of("something-new"))
    }

    @Test
    fun anOldCoreHasNoMetaAndMissingFieldsAreNull() {
        assertNull(update(null).meta)
        assertNull(update("""{"other": 1}""").meta)
        // turn 缺了 parts 读不成；拿不到的数是 null。
        assertNull(update("""{"turn": {"model": "m"}}""").meta)
        val t = update("""{"turn": {"parts": ["已中断"]}}""").meta!!.turn!!
        assertEquals(listOf("已中断"), t.parts)
        assertNull(t.input)
        assertNull(t.tokensPerSecond)
    }

    @Test
    fun theHandshakeDeclaresTheExtension() {
        val with = AgentCapabilities.parse(JSONObject("""{"_meta":{"litemiyu":{"settings":1,"usage":1}}}"""))
        assertEquals(1, with.usageVersion)
        assertNull(AgentCapabilities.parse(JSONObject("""{"_meta":{"litemiyu":{"settings":1}}}""")).usageVersion)
    }
}
