package io.github.miyu_agent.litemiyu.acp

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 核心真实发出的行（`src/test/resources/acp/` 下的抄录）喂给解析：每一条 session/update 都要认成有类型的，不许落进
 * [SessionUpdate.Unknown]；回答照方法读成有类型的结果。
 */
class RecordedTranscriptTest {
    /** 抄录里核心发来的行（`< ` 开头），读成 JSON。 */
    private fun fromCore(resource: String): List<JSONObject> {
        val text = checkNotNull(javaClass.getResourceAsStream(resource)) { "missing $resource" }
            .bufferedReader(Charsets.UTF_8).readText()
        return text.lines().filter { it.startsWith("< ") }.map { JSONObject(it.substring(2)) }
    }

    /** 抄录里应用发出的请求：编号 → 方法。 */
    private fun methods(resource: String): Map<Long, String> {
        val text = javaClass.getResourceAsStream(resource)!!.bufferedReader(Charsets.UTF_8).readText()
        return text.lines().filter { it.startsWith("> ") }.map { JSONObject(it.substring(2)) }
            .filter { it.has("id") }.associate { it.getLong("id") to it.getString("method") }
    }

    @Test
    fun everyUpdateFromTheH4RunIsTyped() {
        val res = "/acp/h4-emu-run1.txt"
        val lines = fromCore(res)
        val sent = methods(res)
        val kinds = mutableListOf<String>()
        for (m in lines) {
            if (m.optString("method") == "session/update") {
                val u = SessionUpdate.parse(m.getJSONObject("params").getJSONObject("update"))
                assertFalse("fell into Unknown: $u", u is SessionUpdate.Unknown)
                kinds.add(u::class.simpleName!!)
                checkUpdate(u)
            } else {
                val method = sent[m.getLong("id")]
                assertNotNull("answer to an id the app never sent: $m", method)
                if (m.has("error")) continue
                val result = m.getJSONObject("result")
                when (method) {
                    "initialize" -> {
                        val r = InitializeResult.parse(result)
                        assertEquals(1, r.protocolVersion)
                        assertTrue(r.agentCapabilities.loadSession && r.agentCapabilities.deleteSession)
                        assertEquals("litemiyu", r.agentInfo!!.name)
                    }
                    "session/new" -> {
                        val options = ConfigOption.parseList(result.getJSONArray("configOptions"))
                        assertEquals("fake/m1", (options.single() as ConfigOption.Select).currentValue)
                    }
                    "session/prompt" -> assertEquals("end_turn", result.getString("stopReason"))
                    else -> throw AssertionError("unexpected method $method")
                }
            }
        }
        assertEquals(
            listOf(
                "AvailableCommandsUpdate", "ToolCall", "ToolCallUpdate", "ToolCall", "ToolCallUpdate",
                "ToolCall", "ToolCallUpdate", "AgentMessageChunk",
            ),
            kinds,
        )
    }

    /**
     * 帮手六对着真核心跑的一遍（两次起的核心，第二次载入第一次的会话）：九种更新都在里面，每条都要认成有类型的；
     * 核心发来的 elicitation/create（旧核心还问人）经一个真的 AcpClient 交成 [UnknownRequest]；回答照各自那一段里发出的方法读。
     */
    @Test
    fun everyLineFromTheRealCoreRunIsTyped() = AcpHarness.acpTest {
        val text = javaClass.getResourceAsStream("/acp/real-core-emu.txt")!!.bufferedReader(Charsets.UTF_8).readText()
        val sections = text.split(Regex("(?m)^# --- ")).drop(1)
        assertEquals(2, sections.size)
        val kinds = sortedSetOf<String>()
        var requests = 0
        for (section in sections) {
            val lines = section.lines().drop(1)
            val sent = lines.filter { it.startsWith("> ") }.map { JSONObject(it.substring(2)) }
                .filter { it.has("id") && it.has("method") }.associate { it.getLong("id") to it.getString("method") }
            for (line in lines.filter { it.startsWith("< ") }) {
                val m = JSONObject(line.substring(2))
                when {
                    m.optString("method") == "session/update" -> {
                        val update = m.getJSONObject("params").getJSONObject("update")
                        val u = SessionUpdate.parse(update)
                        assertFalse("fell into Unknown: $u", u is SessionUpdate.Unknown)
                        kinds.add(update.getString("sessionUpdate"))
                    }
                    m.has("method") -> {
                        AcpHarness().use { h ->
                            h.collect()
                            h.peer.send(line.substring(2))
                            val e = h.event()
                            // 这一份是旧核心录的（还会问人）；核心 027f0ce 起不再发 elicitation/create，应用把它当认不得的请求（AL-3c）
                            assertTrue("request not handed up: $e", e is UnknownRequest)
                            assertEquals("elicitation/create", (e as UnknownRequest).method)
                        }
                        requests++
                    }
                    else -> {
                        val method = sent[m.getLong("id")]
                        assertNotNull("answer to an id never sent: $m", method)
                        val result = m.optJSONObject("result") ?: continue
                        when (method) {
                            "initialize" -> InitializeResult.parse(result)
                            "session/new", "session/load", "session/set_config_option" ->
                                assertTrue(ConfigOption.parseList(result.getJSONArray("configOptions")).all { it is ConfigOption.Select })
                            "session/prompt" -> StopReason(result.getString("stopReason"))
                            // 第二段删了会话以后再列，是空的。
                            "session/list" -> result.getJSONArray("sessions").objects().forEach { assertNotNull(SessionInfo.parse(it)) }
                            else -> {}
                        }
                    }
                }
            }
        }
        assertEquals(1, requests)
        assertEquals(
            sortedSetOf(
                "agent_message_chunk", "agent_thought_chunk", "user_message_chunk", "tool_call", "tool_call_update",
                "available_commands_update", "usage_update", "compaction_update", "notice",
            ),
            kinds,
        )
    }

    private fun checkUpdate(u: SessionUpdate) {
        when (u) {
            is SessionUpdate.ToolCall -> {
                assertTrue(u.toolCallId.contains('/'))
                assertNotNull(u.kind)
                assertNotNull(u.name)
                if (u.name == "write") {
                    val diff = u.content.single() as ToolCallContent.Diff
                    assertTrue(diff.newText.endsWith("✅\n"))
                }
            }
            is SessionUpdate.ToolCallUpdate -> {
                assertEquals(ToolCallStatus.COMPLETED, u.status)
                u.content?.forEach { assertFalse(it is ToolCallContent.Unknown) }
            }
            is SessionUpdate.AgentMessageChunk -> assertTrue((u.content as ContentBlock.Text).text.endsWith("。"))
            else -> {}
        }
    }
}
