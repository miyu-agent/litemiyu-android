package io.github.miyu_agent.litemiyu.acp

import io.github.miyu_agent.litemiyu.acp.AcpHarness.Companion.SID
import io.github.miyu_agent.litemiyu.acp.AcpHarness.Companion.acpTest
import kotlinx.coroutines.async
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** 握手、会话的开关列删、配置项：照核心实际的回答（litemiyu2 cli/acp/ 的代码）写剧本。 */
class AcpSessionTest {
    private val h = AcpHarness()

    @After
    fun tearDown() = h.close()

    @Test
    fun initializeDeclaresOurCapabilitiesAndReadsTheCores() = acpTest {
        val answer = async { h.client.initialize(Implementation("litemiyu-android", "LiteMiyu 安卓🙂", "0.0.1")) }
        val sent = h.expect("initialize")
        val p = sent.getJSONObject("params")
        assertEquals(1, p.getInt("protocolVersion"))
        val caps = p.getJSONObject("clientCapabilities")
        assertFalse(caps.getJSONObject("fs").getBoolean("readTextFile"))
        assertFalse(caps.getBoolean("terminal"))
        // 核心 027f0ce（clitools）删了问人的 ask_user：应用不再声明 elicitation（AL-3c）
        assertFalse(caps.has("elicitation"))
        assertTrue(caps.getJSONObject("session").has("notices"))
        assertTrue(caps.getJSONObject("session").has("compaction"))
        assertEquals("LiteMiyu 安卓🙂", p.getJSONObject("clientInfo").getString("title"))
        h.peer.result(
            sent.getLong("id"),
            json(
                """{"agentCapabilities":{"loadSession":true,"mcpCapabilities":{"http":true,"sse":false},
                "promptCapabilities":{"audio":false,"embeddedContext":true,"image":true},
                "sessionCapabilities":{"close":{},"delete":{},"list":{},"resume":{}},
                "_meta":{"litemiyu":{"settings":1}}},
                "agentInfo":{"name":"litemiyu","title":"LiteMiyu","version":"2026.11.2"},"authMethods":[],"protocolVersion":1}""",
            ),
        )
        val r = answer.await()
        assertEquals(1, r.protocolVersion)
        val c = r.agentCapabilities
        assertTrue(c.loadSession && c.image && c.embeddedContext && !c.audio)
        assertTrue(c.listSessions && c.resumeSession && c.closeSession && c.deleteSession)
        assertTrue(c.mcpHttp && !c.mcpSse)
        assertEquals(1, c.settingsVersion)
        assertEquals(Implementation("litemiyu", "LiteMiyu", "2026.11.2"), r.agentInfo)
    }

    @Test
    fun withoutMetaThereIsNoSettingsVersionAndCapabilitiesCanBeTurnedOff() = acpTest {
        val answer = async {
            h.client.initialize(Implementation("t", null, "1"), ClientCapabilities(notices = false, compaction = false))
        }
        val sent = h.expect("initialize")
        val caps = sent.getJSONObject("params").getJSONObject("clientCapabilities")
        assertFalse(caps.has("elicitation"))
        assertFalse(caps.has("session"))
        h.peer.result(sent.getLong("id"), json("""{"protocolVersion":1,"agentCapabilities":{"loadSession":true}}"""))
        assertNull(answer.await().agentCapabilities.settingsVersion)
    }

    @Test
    fun newSessionReadsConfigOptionsThenCommandsArrive() = acpTest {
        h.collect()
        val answer = async { h.client.newSession("/data/user/0/x/files/work") }
        val sent = h.expect("session/new")
        assertEquals("/data/user/0/x/files/work", sent.getJSONObject("params").getString("cwd"))
        assertEquals(0, sent.getJSONObject("params").getJSONArray("mcpServers").length())
        h.peer.result(sent.getLong("id"), json("""{"sessionId":"$SID","configOptions":$OPTIONS}"""))
        h.sendUpdate(json(COMMANDS))
        val opened = answer.await()
        assertEquals(SID, opened.sessionId)
        val model = opened.configOptions[0] as ConfigOption.Select
        assertEquals(ConfigOption.MODEL, model.id)
        assertEquals(ConfigOption.CATEGORY_MODEL, model.category)
        assertEquals("fake/m1", model.currentValue)
        assertEquals(listOf("fake/m1", "fake/m2"), model.options.map { it.value })
        assertEquals("模型二🙂", model.options[1].name)
        val effort = opened.configOptions[1] as ConfigOption.Select
        assertEquals(ConfigOption.CATEGORY_THOUGHT_LEVEL, effort.category)
        assertEquals(ConfigOption.EFFORT_DEFAULT, effort.currentValue)
        val commands = h.update<SessionUpdate.AvailableCommandsUpdate>()
        assertEquals(listOf("compact", "clear"), commands.commands.map { it.name })
        assertEquals("要留下什么（可省）🙂", commands.commands[0].inputHint)
        assertNull(commands.commands[1].inputHint)
    }

    @Test
    fun newSessionWithoutAModelFailsWithTheCoresMessage() = acpTest {
        val answer = async { runCatching { h.client.newSession("/w") } }
        val sent = h.expect("session/new")
        h.peer.error(sent.getLong("id"), -32603, "no usable model: none is set up. run 'litemiyu config' to add one")
        val e = answer.await().exceptionOrNull() as RpcException
        assertEquals(RpcException.INTERNAL_ERROR, e.code)
        assertTrue(e.message!!.startsWith("no usable model"))
    }

    @Test
    fun listSessionsReadsEveryEntry() = acpTest {
        val answer = async { h.client.listSessions(cwd = "/w") }
        val sent = h.expect("session/list")
        assertEquals("/w", sent.getJSONObject("params").getString("cwd"))
        assertFalse(sent.getJSONObject("params").has("cursor"))
        h.peer.result(
            sent.getLong("id"),
            json(
                """{"sessions":[{"sessionId":"$SID","cwd":"/w","updatedAt":"2026-12-03T02:01:36.33Z","title":"第一句话✅"},
                {"sessionId":"01a237b5-0000-7000-8000-000000000000","cwd":"/w","updatedAt":"2026-12-03T01:00:00Z"},
                {"cwd":"/no-id"}]}""",
            ),
        )
        val list = answer.await()
        assertEquals(2, list.sessions.size)
        assertEquals(SessionInfo(SID, "/w", "第一句话✅", "2026-12-03T02:01:36.33Z"), list.sessions[0])
        assertNull(list.sessions[1].title)
        assertNull(list.nextCursor)
    }

    @Test
    fun loadReplaysHistoryBeforeTheAnswerAndMarksTheEnd() = acpTest {
        h.collect()
        val answer = async { h.client.loadSession(SID, "/w") }
        val sent = h.expect("session/load")
        assertEquals(SID, sent.getJSONObject("params").getString("sessionId"))
        h.sendUpdate(json("""{"sessionUpdate":"user_message_chunk","content":{"type":"text","text":"跑一下命令🙂"}}"""))
        h.sendUpdate(json("""{"sessionUpdate":"agent_message_chunk","content":{"type":"text","text":"好的✅"}}"""))
        h.peer.result(sent.getLong("id"), json("""{"configOptions":$OPTIONS}"""))
        h.sendUpdate(json(COMMANDS))
        assertEquals("跑一下命令🙂", (h.update<SessionUpdate.UserMessageChunk>().content as ContentBlock.Text).text)
        assertEquals("好的✅", (h.update<SessionUpdate.AgentMessageChunk>().content as ContentBlock.Text).text)
        assertEquals(SID, h.next<AcpEvent.ReplayFinished>().sessionId)
        h.update<SessionUpdate.AvailableCommandsUpdate>()
        assertEquals(SID, answer.await().sessionId)
        assertEquals(2, answer.await().configOptions.size)
    }

    /** 上层等 load 返回以后才开始收事件：重放了一万条也不卡住（队列无界）。 */
    @Test
    fun aHugeReplayDoesNotBlockTheAnswerEvenIfNobodyIsCollecting() = acpTest {
        val answer = async { h.client.loadSession(SID, "/w") }
        val sent = h.expect("session/load")
        repeat(10_000) { i ->
            h.sendUpdate(json("""{"sessionUpdate":"agent_message_chunk","content":{"type":"text","text":"第${i}段🙂"}}"""))
        }
        h.peer.result(sent.getLong("id"), json("""{"configOptions":[]}"""))
        answer.await()
        h.collect()
        repeat(10_000) { i ->
            assertEquals("第${i}段🙂", (h.update<SessionUpdate.AgentMessageChunk>().content as ContentBlock.Text).text)
        }
        h.next<AcpEvent.ReplayFinished>()
    }

    @Test
    fun loadingAMissingSessionFailsWithNotFound() = acpTest {
        h.collect()
        val answer = async { runCatching { h.client.loadSession(SID, "/w") } }
        val sent = h.expect("session/load")
        h.peer.error(sent.getLong("id"), -32002, "没有这个会话", JSONObject().put("sessionId", SID))
        val e = answer.await().exceptionOrNull() as RpcException
        assertEquals(RpcException.NOT_FOUND, e.code)
        assertEquals(SID, e.dataString("sessionId"))
        h.noEvent()
    }

    @Test
    fun resumeCloseDeleteSendTheSessionId() = acpTest {
        val resumed = async { h.client.resumeSession(SID, "/w") }
        val r = h.expect("session/resume")
        assertEquals("/w", r.getJSONObject("params").getString("cwd"))
        h.peer.result(r.getLong("id"), json("""{"configOptions":$OPTIONS}"""))
        assertEquals(SID, resumed.await().sessionId)
        val closed = async { h.client.closeSession(SID) }
        val c = h.expect("session/close")
        assertEquals(SID, c.getJSONObject("params").getString("sessionId"))
        h.peer.result(c.getLong("id"), JSONObject())
        closed.await()
        val deleted = async { h.client.deleteSession(SID) }
        val d = h.expect("session/delete")
        h.peer.result(d.getLong("id"), JSONObject())
        deleted.await()
        val refused = async { runCatching { h.client.deleteSession(SID) } }
        h.peer.error(h.expect("session/delete").getLong("id"), -32603, "会话在别处开着")
        assertEquals(-32603, (refused.await().exceptionOrNull() as RpcException).code)
    }

    @Test
    fun setConfigOptionReturnsTheWholeList() = acpTest {
        val answer = async { h.client.setConfigOption(SID, ConfigOption.MODEL, "fake/m2") }
        val sent = h.expect("session/set_config_option")
        val p = sent.getJSONObject("params")
        assertEquals("model", p.getString("configId"))
        assertEquals("fake/m2", p.getString("value"))
        assertFalse(p.has("type"))
        h.peer.result(sent.getLong("id"), json("""{"configOptions":${OPTIONS.replace("\"currentValue\":\"fake/m1\"", "\"currentValue\":\"fake/m2\"")}}"""))
        assertEquals("fake/m2", (answer.await()[0] as ConfigOption.Select).currentValue)
        val effort = async { runCatching { h.client.setConfigOption(SID, ConfigOption.EFFORT, "极高") } }
        h.peer.error(h.expect("session/set_config_option").getLong("id"), -32602, "没有这一项")
        assertEquals(-32602, (effort.await().exceptionOrNull() as RpcException).code)
        val toggle = async { runCatching { h.client.setConfigOption(SID, "x", true) } }
        val t = h.expect("session/set_config_option").getJSONObject("params")
        assertEquals("boolean", t.getString("type"))
        assertEquals(true, t.getBoolean("value"))
        toggle.cancel()
    }

    @Test
    fun configOptionsOfOtherShapes() {
        val list = ConfigOption.parseList(
            org.json.JSONArray(
                """[{"id":"t","name":"开关","type":"boolean","currentValue":true},
                {"id":"g","name":"分组","type":"select","currentValue":"a","options":[{"group":"g1","name":"第一组","options":[{"value":"a","name":"甲"}]}]},
                {"id":"w","name":"未来","type":"slider"},{"name":"no id"},
                {"id":"broken","type":"select"}]""",
            ),
        )
        assertEquals(4, list.size)
        assertTrue((list[0] as ConfigOption.Toggle).currentValue)
        val g = list[1] as ConfigOption.Select
        assertEquals(SelectOption("a", "甲", null, "第一组"), g.options.single())
        assertEquals("slider", (list[2] as ConfigOption.Unknown).type)
        assertTrue(list[3] is ConfigOption.Unknown)
    }

    @Test
    fun aResultOfTheWrongShapeIsReportedNotCrashed() = acpTest {
        val answer = async { runCatching { h.client.newSession("/w") } }
        h.peer.result(h.expect("session/new").getLong("id"), json("""{"configOptions":[]}"""))
        val e = answer.await().exceptionOrNull()
        assertTrue("$e", e is UnexpectedResponseException && "sessionId" in e.message!!)
    }

    @Test
    fun eventsCanBeCollectedOnlyOnce() = acpTest {
        h.collect()
        Thread.sleep(100)
        try {
            h.client.events.collect { }
            fail("expected IllegalStateException")
        } catch (_: IllegalStateException) {
        }
    }

    companion object {
        const val OPTIONS = """[{"category":"model","currentValue":"fake/m1","id":"model","name":"Model",
            "options":[{"description":"fake","name":"m1","value":"fake/m1"},{"description":"fake/m2","name":"模型二🙂","value":"fake/m2"}],"type":"select"},
            {"id":"effort","name":"思考程度","category":"thought_level","type":"select","currentValue":"default",
            "options":[{"value":"default","name":"继承默认设置"},{"value":"high","name":"high"}]}]"""
        const val COMMANDS = """{"availableCommands":[{"description":"Compact the context","input":{"hint":"要留下什么（可省）🙂"},"name":"compact"},
            {"description":"Clear the context","name":"clear"}],"sessionUpdate":"available_commands_update"}"""
    }
}
