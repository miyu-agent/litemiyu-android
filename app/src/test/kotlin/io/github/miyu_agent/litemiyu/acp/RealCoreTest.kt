package io.github.miyu_agent.litemiyu.acp

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test

/**
 * 对着设备上的真核心走一遍（默认不跑，见 [RealCore]）：握手、新会话、一轮带工具的话、提问、取消一轮、换思考程度和模型、
 * /compact、列会话；关掉以后另起一个核心载入旧会话，核对重放出来的和当初收到的对得上；最后删会话。
 * 假模型是 tools/fake-model-acp.py。
 */
class RealCoreTest {
    @Before
    fun onlyWhenAsked() = assumeTrue("set LITEMIYU_REAL_CORE=1 to run against a real core", RealCore.enabled)

    private fun texts(events: List<AcpEvent>, pick: (SessionUpdate) -> ContentBlock?): String =
        events.filterIsInstance<AcpEvent.Update>().mapNotNull { pick(it.update) }
            .joinToString("") { (it as ContentBlock.Text).text }

    private val message: (SessionUpdate) -> ContentBlock? = { (it as? SessionUpdate.AgentMessageChunk)?.content }
    private val thought: (SessionUpdate) -> ContentBlock? = { (it as? SessionUpdate.AgentThoughtChunk)?.content }

    @Test
    fun aWholeSessionAgainstTheRealCore() = runBlocking(Dispatchers.Default) {
        withTimeout(600_000) { supervisorScope { walk() } }
    }

    private suspend fun kotlinx.coroutines.CoroutineScope.walk() {
        val sid: String
        val firstTurn: List<AcpEvent>
        val cwd: String
        RealCore("first").use { core ->
            cwd = "${core.dir}/work"
            val c = core.client
            // 握手。
            val hello = c.initialize(Implementation("litemiyu-android-test", "ACP 客户端测试🙂", "0.0.1"))
            assertEquals(1, hello.protocolVersion)
            val caps = hello.agentCapabilities
            assertTrue(caps.loadSession && caps.listSessions && caps.resumeSession && caps.closeSession && caps.deleteSession)
            assertTrue(caps.image)
            println("core ${hello.agentInfo}; settings extension: ${caps.settingsVersion}")

            // 新会话：带一个不合规矩的 MCP 服务，核心应当照开会话、报一条 notice。
            val bad = JSONArray().put(JSONObject().put("name", "坏的服务").put("command", "").put("args", JSONArray()).put("env", JSONArray()))
            val opened = c.newSession(cwd, bad)
            sid = opened.sessionId
            val model = opened.configOptions.first { it.id == ConfigOption.MODEL } as ConfigOption.Select
            assertEquals("fake/m1", model.currentValue)
            assertTrue(model.options.map { it.value }.containsAll(listOf("fake/m1", "fake/m2")))
            val effort = opened.configOptions.first { it.id == ConfigOption.EFFORT } as ConfigOption.Select
            assertEquals(listOf("default", "low", "high"), effort.options.map { it.value })
            val afterOpen = core.until { it is AcpEvent.Update && it.update is SessionUpdate.AvailableCommandsUpdate }
            assertEquals(listOf("compact", "clear"), ((afterOpen.last() as AcpEvent.Update).update as SessionUpdate.AvailableCommandsUpdate).commands.map { it.name })
            val notice = core.event(10)
            println("after open: $notice")
            assertTrue("expected a notice for the refused MCP server, got $notice", notice is AcpEvent.Update && notice.update is SessionUpdate.Notice)

            // 一轮带工具的话。
            assertEquals(StopReason.END_TURN, c.prompt(sid, listOf(ContentBlock.Text("REAL-TOOL 跑个命令🙂"))))
            firstTurn = core.until { it is AcpEvent.PromptFinished }
            firstTurn.forEach { e -> if (e is AcpEvent.Update) assertFalse("unknown update $e", e.update is SessionUpdate.Unknown) }
            val call = firstTurn.mapNotNull { (it as? AcpEvent.Update)?.update as? SessionUpdate.ToolCall }.single()
            assertEquals("shell", call.name)
            assertEquals(ToolKind.EXECUTE, call.kind)
            val done = firstTurn.mapNotNull { (it as? AcpEvent.Update)?.update as? SessionUpdate.ToolCallUpdate }.last()
            assertEquals(call.toolCallId, done.toolCallId)
            assertEquals(ToolCallStatus.COMPLETED, done.status)
            val out = ((done.content!!.single() as ToolCallContent.Content).content as ContentBlock.Text).text
            assertTrue(out, out.contains("你好🙂\n第二行✅"))
            assertEquals("工具跑完了✅", texts(firstTurn, message))
            assertEquals("先跑一下命令🤔看到输出了", texts(firstTurn, thought))
            val usage = core.next<AcpEvent.Update>().update as SessionUpdate.UsageUpdate
            assertEquals(128000L, usage.size)
            assertTrue(usage.used > 0)

            // 提问：模型调 ask_user，核心发 elicitation/create。
            val asked = async { c.prompt(sid, listOf(ContentBlock.Text("REAL-ASK 问我一个问题"))) }
            val form = core.next<ElicitationRequest>()
            assertEquals(sid, form.sessionId)
            assertEquals("选哪个颜色？🎨", form.message)
            assertEquals(listOf("红", "绿"), form.fields.first { it.name == "q1" }.choices)
            assertTrue(form.accept(mapOf("q1" to "绿")))
            assertEquals(StopReason.END_TURN, asked.await())
            val askTurn = core.until { it is AcpEvent.PromptFinished }
            assertTrue(texts(askTurn, message), texts(askTurn, message).contains("绿"))

            // 取消一轮：慢慢出字，收到第一段就取消。
            val slow = async { c.prompt(sid, listOf(ContentBlock.Text("REAL-SLOW 慢慢说"))) }
            core.until { it is AcpEvent.Update && it.update is SessionUpdate.AgentMessageChunk }
            c.cancel(sid)
            assertEquals(StopReason.CANCELLED, slow.await())
            assertEquals(StopReason.CANCELLED, core.next<AcpEvent.PromptFinished>().stopReason)

            // 换思考程度、换模型。
            val high = c.setConfigOption(sid, ConfigOption.EFFORT, "high")
            assertEquals("high", (high.first { it.id == ConfigOption.EFFORT } as ConfigOption.Select).currentValue)
            val m2 = c.setConfigOption(sid, ConfigOption.MODEL, "fake/m2")
            assertEquals("fake/m2", (m2.first { it.id == ConfigOption.MODEL } as ConfigOption.Select).currentValue)
            assertNull("m2 has no effort levels", m2.firstOrNull { it.id == ConfigOption.EFFORT })
            val refused = runCatching { c.setConfigOption(sid, ConfigOption.MODEL, "fake/nobody") }.exceptionOrNull()
            assertEquals(RpcException.INVALID_PARAMS, (refused as RpcException).code)

            // /compact：压缩的开始、结束，和一句结果。
            assertEquals(StopReason.END_TURN, c.prompt(sid, listOf(ContentBlock.Text("/compact 只留结论"))))
            val compactTurn = core.until { it is AcpEvent.PromptFinished }
            val compactions = compactTurn.mapNotNull { (it as? AcpEvent.Update)?.update as? SessionUpdate.CompactionUpdate }
            println("compaction updates: ${compactions.map { it.status.wire + (it.error?.let { e -> " ($e)" } ?: "") }}; said: ${texts(compactTurn, message)}")
            assertEquals(CompactionStatus.IN_PROGRESS, compactions.first().status)
            assertEquals(compactions.first().compactionId, compactions.last().compactionId)
            assertEquals(CompactionStatus.COMPLETED, compactions.last().status)

            // 列会话。
            val listed = c.listSessions(cwd)
            assertNotNull(listed.sessions.firstOrNull { it.sessionId == sid })
            println("listed: ${listed.sessions.first { it.sessionId == sid }}")
            println("first core stderr (last lines): ${core.stderr.takeLast(5)}; client log: ${core.logs}")
            assertTrue("client log should be empty: ${core.logs}", core.logs.isEmpty())
        }

        // 另起一个核心载入旧会话：重放的和当初收到的对得上。
        RealCore("second").use { core ->
            val c = core.client
            c.initialize(Implementation("litemiyu-android-test", null, "0.0.1"))
            val loaded = async { c.loadSession(sid, cwd) }
            val replay = core.until { it is AcpEvent.ReplayFinished }
            assertEquals(sid, loaded.await().sessionId)
            replay.forEach { e -> if (e is AcpEvent.Update) assertFalse("unknown update $e", e.update is SessionUpdate.Unknown) }
            val said = replay.mapNotNull { ((it as? AcpEvent.Update)?.update as? SessionUpdate.UserMessageChunk)?.content as? ContentBlock.Text }
            assertEquals("REAL-TOOL 跑个命令🙂", said.first().text)
            println("replayed ${replay.size - 1} updates; user messages: ${said.map { it.text }}")
            // 第一轮：取重放里第一句话和第二句话之间的那一段，和当初收到的逐项比。
            val updates = replay.filterIsInstance<AcpEvent.Update>().map { it.update }
            val start = updates.indexOfFirst { it is SessionUpdate.UserMessageChunk } + 1
            val end = updates.drop(start).indexOfFirst { it is SessionUpdate.UserMessageChunk }.let { if (it < 0) updates.size else start + it }
            val replayed = updates.subList(start, end)
            val live = firstTurn.filterIsInstance<AcpEvent.Update>().map { it.update }
            assertEquals(describe(live), describe(replayed))

            c.deleteSession(sid)
            assertNull(c.listSessions(cwd).sessions.firstOrNull { it.sessionId == sid })
        }
    }

    /** 一串更新的可比较的写法：片段按种类合并成整段字，工具调用比编号、标题、工具名、种类、参数，结果比状态和字。 */
    private fun describe(updates: List<SessionUpdate>): List<String> {
        val out = mutableListOf<String>()
        for (u in updates) {
            val line = when (u) {
                is SessionUpdate.AgentThoughtChunk -> "thought:" + (u.content as ContentBlock.Text).text
                is SessionUpdate.AgentMessageChunk -> "message:" + (u.content as ContentBlock.Text).text
                is SessionUpdate.ToolCall -> "call:${u.toolCallId}|${u.title}|${u.name}|${u.kind?.wire}|${u.rawInput}"
                is SessionUpdate.ToolCallUpdate -> "done:${u.toolCallId}|${u.status?.wire}|" +
                    u.content?.joinToString { ((it as ToolCallContent.Content).content as ContentBlock.Text).text }
                else -> continue
            }
            val kind = line.substringBefore(':')
            if ((kind == "thought" || kind == "message") && out.lastOrNull()?.startsWith("$kind:") == true) {
                out[out.size - 1] = out.last() + line.substringAfter(':')
            } else {
                out.add(line)
            }
        }
        return out
    }
}
