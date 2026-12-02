package io.github.miyu_agent.litemiyu.acp

import io.github.miyu_agent.litemiyu.acp.AcpHarness.Companion.SID
import io.github.miyu_agent.litemiyu.acp.AcpHarness.Companion.acpTest
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.toList
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 一轮对话：发话、核心发来的每种更新、要人确认、提问、取消、出错、断开。 */
class AcpTurnTest {
    private val h = AcpHarness()

    @After
    fun tearDown() = h.close()

    @Test
    fun promptSendsTextAndImageAndEveryUpdateKindArrivesInOrder() = acpTest {
        h.collect()
        val answer = async {
            h.client.prompt(SID, listOf(ContentBlock.Text("看看这张图🙂"), ContentBlock.Image("aGk=", "image/png")))
        }
        val sent = h.expect("session/prompt")
        val prompt = sent.getJSONObject("params").getJSONArray("prompt")
        assertEquals(json("""{"type":"text","text":"看看这张图🙂"}""").toString(), prompt.getJSONObject(0).toString())
        assertEquals("image", prompt.getJSONObject(1).getString("type"))
        assertEquals("aGk=", prompt.getJSONObject(1).getString("data"))
        assertEquals("image/png", prompt.getJSONObject(1).getString("mimeType"))
        for (u in TURN) h.sendUpdate(json(u))
        h.peer.result(sent.getLong("id"), json("""{"stopReason":"end_turn"}"""))
        h.sendUpdate(json("""{"sessionUpdate":"usage_update","used":12345,"size":128000,"cost":{"amount":0.0123,"currency":"CNY"}}"""))

        assertEquals("先想一想…🤔", text(h.update<SessionUpdate.AgentThoughtChunk>().content))
        val call = h.update<SessionUpdate.ToolCall>()
        assertEquals("4/call_a2_2", call.toolCallId)
        assertEquals("Write /w/a2-写读.txt", call.title)
        assertEquals("write", call.name)
        assertEquals(ToolKind.EDIT, call.kind)
        assertEquals(ToolCallStatus.IN_PROGRESS, call.status)
        assertEquals(listOf(ToolCallLocation("/w/a2-写读.txt")), call.locations)
        val diff = call.content.single() as ToolCallContent.Diff
        assertNull(diff.oldText)
        assertEquals("你好🙂\n第二行 ✅\n", diff.newText)
        assertEquals("你好🙂\n第二行 ✅\n", (call.rawInput as JSONObject).getString("content"))
        val done = h.update<SessionUpdate.ToolCallUpdate>()
        assertEquals(ToolCallStatus.COMPLETED, done.status)
        assertNull("no content given means keep the old one", done.content)
        val shell = h.update<SessionUpdate.ToolCall>()
        assertEquals(ToolKind.EXECUTE, shell.kind)
        assertTrue(shell.content.isEmpty() && shell.locations.isEmpty())
        val out = h.update<SessionUpdate.ToolCallUpdate>()
        assertEquals(ToolCallStatus.FAILED, out.status)
        assertEquals("命令失败：权限不够😢", text((out.content!!.single() as ToolCallContent.Content).content))
        assertEquals("三件工具都回来了✅", text(h.update<SessionUpdate.AgentMessageChunk>().content))
        val compacting = h.update<SessionUpdate.CompactionUpdate>()
        assertEquals(CompactionStatus.IN_PROGRESS, compacting.status)
        val failed = h.update<SessionUpdate.CompactionUpdate>()
        assertEquals(compacting.compactionId, failed.compactionId)
        assertEquals(CompactionStatus.FAILED, failed.status)
        assertEquals("摘要请求超时⏰", failed.error)
        val notice = h.update<SessionUpdate.Notice>()
        assertEquals(NoticeSeverity.WARNING, notice.severity)
        assertEquals("MCP 服务 甲 没接上🔌", notice.title)
        val finished = h.next<AcpEvent.PromptFinished>()
        assertEquals(StopReason.END_TURN, finished.stopReason)
        assertNull(finished.error)
        val usage = h.update<SessionUpdate.UsageUpdate>()
        assertEquals(12345L, usage.used)
        assertEquals(128000L, usage.size)
        assertEquals(Cost(0.0123, "CNY"), usage.cost)
        assertEquals(StopReason.END_TURN, answer.await())
    }

    @Test
    fun cancelSendsTheNotificationAndThePromptEndsCancelled() = acpTest {
        h.collect()
        val answer = async { h.client.prompt(SID, listOf(ContentBlock.Text("慢慢来"))) }
        val sent = h.expect("session/prompt")
        h.client.cancel(SID)
        val cancel = h.expect("session/cancel")
        assertFalse(cancel.has("id"))
        assertEquals(SID, cancel.getJSONObject("params").getString("sessionId"))
        h.peer.result(sent.getLong("id"), json("""{"stopReason":"cancelled"}"""))
        assertEquals(StopReason.CANCELLED, answer.await())
        assertEquals(StopReason.CANCELLED, h.next<AcpEvent.PromptFinished>().stopReason)
    }

    @Test
    fun aFailedTurnThrowsWithTheClassAndIsMarkedInTheStream() = acpTest {
        h.collect()
        val answer = async { runCatching { h.client.prompt(SID, listOf(ContentBlock.Text("x"))) } }
        val sent = h.expect("session/prompt")
        h.peer.error(sent.getLong("id"), -32603, "供应商回了 401：密钥不对🔑", JSONObject().put("class", "auth"))
        val e = answer.await().exceptionOrNull() as RpcException
        assertEquals("auth", e.dataString("class"))
        val marked = h.next<AcpEvent.PromptFinished>()
        assertNull(marked.stopReason)
        assertEquals("auth", marked.error!!.dataString("class"))
    }

    @Test
    fun otherPromptBlocksAreWrittenTheWayTheCoreReadsThem() {
        assertEquals(
            json("""{"type":"resource_link","uri":"file:///sdcard/a.txt","name":"a.txt"}""").toString(),
            ContentBlock.ResourceLink("file:///sdcard/a.txt", "a.txt").toJson().toString(),
        )
        val r = ContentBlock.Resource("file:///b.md", "内容✅").toJson()
        assertEquals("resource", r.getString("type"))
        assertEquals("内容✅", r.getJSONObject("resource").getString("text"))
    }

    @Test
    fun permissionRequestIsTypedAndAnsweredWithTheChosenOption() = acpTest {
        h.collect()
        h.sendUpdate(json("""{"sessionUpdate":"tool_call","toolCallId":"6/call_1","title":"删掉临时文件🗑","kind":"execute","status":"pending"}"""))
        h.peer.request(1, "session/request_permission", json(PERMISSION))
        val pending = h.update<SessionUpdate.ToolCall>()
        assertEquals(ToolCallStatus.PENDING, pending.status)
        assertNull(pending.name)
        val ask = h.next<PermissionRequest>()
        assertEquals(SID, ask.sessionId)
        assertEquals("6/call_1", ask.toolCall.toolCallId)
        assertEquals("rm -rf /data/local/tmp/x", (ask.toolCall.rawInput as JSONObject).getString("command"))
        assertEquals(listOf("allow_once", "reject"), ask.options.map { it.optionId })
        assertEquals(PermissionOptionKind.REJECT_ONCE, ask.options[1].kind)
        assertEquals("允许这一次✅", ask.options[0].name)
        assertTrue(ask.select("allow_once"))
        assertFalse(ask.select("reject"))
        val back = h.peer.next()
        assertEquals(1, back.getInt("id"))
        assertEquals(json("""{"outcome":"selected","optionId":"allow_once"}""").toString(), back.getJSONObject("result").getJSONObject("outcome").toString())

        h.peer.request(2, "session/request_permission", json(PERMISSION))
        assertTrue(h.next<PermissionRequest>().cancelled())
        assertEquals("cancelled", h.peer.next().getJSONObject("result").getJSONObject("outcome").getString("outcome"))
    }

    @Test
    fun aWithdrawnPermissionIsMarkedAndNotAnswered() = acpTest {
        h.collect()
        h.peer.request(5, "session/request_permission", json(PERMISSION))
        val ask = h.next<PermissionRequest>()
        h.peer.notification("\$/cancel_request", JSONObject().put("requestId", 5))
        assertEquals(5L, (h.next<AcpEvent.RequestWithdrawn>().requestId as Number).toLong())
        assertTrue(ask.withdrawn)
        assertFalse(ask.select("allow_once"))
        assertNull(h.peer.poll())
    }

    @Test
    fun elicitationFormIsReadInQuestionOrderAndAnswered() = acpTest {
        h.collect()
        h.peer.request(3, "elicitation/create", json(FORM))
        val form = h.next<ElicitationRequest>()
        assertEquals(SID, form.sessionId)
        assertEquals("2/call_9", form.toolCallId)
        assertEquals("几个问题🙂", form.message)
        assertEquals(listOf("q1", "q1_other", "q2", "q2_other", "q3"), form.fields.map { it.name })
        assertEquals(listOf("甲", "乙"), form.fields[0].choices)
        assertEquals("array", form.fields[2].type)
        assertEquals(listOf("红", "绿", "蓝"), form.fields[2].choices)
        assertNull(form.fields[4].choices)
        assertEquals("为什么？✅", form.fields[4].title)
        assertTrue(form.accept(mapOf("q1" to "乙", "q2" to listOf("红", "蓝"), "q3" to "因为好看🌈")))
        val back = h.peer.next()
        assertEquals(3, back.getInt("id"))
        val result = back.getJSONObject("result")
        assertEquals("accept", result.getString("action"))
        assertEquals("红", result.getJSONObject("content").getJSONArray("q2").getString(0))
        assertEquals("因为好看🌈", result.getJSONObject("content").getString("q3"))

        h.peer.request(4, "elicitation/create", json(FORM))
        assertTrue(h.next<ElicitationRequest>().decline())
        assertEquals("decline", h.peer.next().getJSONObject("result").getString("action"))
    }

    @Test
    fun unknownThingsAreHandedUpRaw() = acpTest {
        h.collect()
        h.sendUpdate(json("""{"sessionUpdate":"session_message","message":{"text":"未来的种类🙂"}}"""))
        h.sendUpdate(json("""{"sessionUpdate":"tool_call","title":"缺编号"}"""))
        h.sendUpdate(json("""{"sessionUpdate":"agent_message_chunk","content":{"type":"audio","data":"AAAA","mimeType":"audio/wav"}}"""))
        h.peer.notification("session/update", JSONObject().put("update", JSONObject()))
        h.peer.notification("_litemiyu/something", JSONObject().put("x", "字🙂"))
        h.peer.request(9, "fs/read_text_file", JSONObject().put("path", "/x"))
        h.peer.request(10, "elicitation/create", json("""{"sessionId":"$SID","mode":"url","url":"https://example.com","message":"去网页"}"""))
        h.peer.request(11, "session/request_permission", JSONObject().put("sessionId", SID))

        val future = h.update<SessionUpdate.Unknown>()
        assertEquals("session_message", future.kind)
        assertEquals("未来的种类🙂", future.raw.getJSONObject("message").getString("text"))
        val broken = h.update<SessionUpdate.Unknown>()
        assertEquals("tool_call", broken.kind)
        assertTrue(broken.problem!!.contains("toolCallId"))
        val audio = h.update<SessionUpdate.AgentMessageChunk>().content as ContentBlock.Unknown
        assertEquals("audio", audio.type)
        assertEquals("session/update", h.next<AcpEvent.UnknownNotification>().method)
        val ext = h.next<AcpEvent.UnknownNotification>()
        assertEquals("字🙂", (ext.params as JSONObject).getString("x"))
        val fs = h.next<UnknownRequest>()
        assertEquals("fs/read_text_file", fs.method)
        assertTrue(fs.fail(RpcException.METHOD_NOT_FOUND, "not supported"))
        assertEquals(-32601, h.peer.next().getJSONObject("error").getInt("code"))
        assertEquals("elicitation/create", h.next<UnknownRequest>().method)
        assertEquals("session/request_permission", h.next<UnknownRequest>().method)
    }

    @Test
    fun disconnectIsTheLastEventAndFailsTheWaitingPrompt() = acpTest {
        val answer = async { runCatching { h.client.prompt(SID, listOf(ContentBlock.Text("x"))) } }
        h.expect("session/prompt")
        h.sendUpdate(json("""{"sessionUpdate":"agent_message_chunk","content":{"type":"text","text":"说到一半"}}"""))
        h.peer.hangUp()
        assertTrue(answer.await().exceptionOrNull() is ConnectionClosedException)
        val all = h.client.events.toList()
        assertEquals(2, all.size)
        assertTrue(all[0] is AcpEvent.Update)
        assertTrue(all[1] is AcpEvent.Disconnected)
        assertNull((all[1] as AcpEvent.Disconnected).cause)
        assertTrue(h.client.isClosed)
    }

    private fun text(b: ContentBlock) = (b as ContentBlock.Text).text

    companion object {
        val TURN = listOf(
            """{"sessionUpdate":"agent_thought_chunk","content":{"type":"text","text":"先想一想…🤔"}}""",
            """{"content":[{"newText":"你好🙂\n第二行 ✅\n","oldText":null,"path":"/w/a2-写读.txt","type":"diff"}],"kind":"edit",
               "locations":[{"path":"/w/a2-写读.txt"}],"name":"write","rawInput":{"content":"你好🙂\n第二行 ✅\n","file_path":"/w/a2-写读.txt"},
               "sessionUpdate":"tool_call","status":"in_progress","title":"Write /w/a2-写读.txt","toolCallId":"4/call_a2_2"}""",
            """{"sessionUpdate":"tool_call_update","status":"completed","toolCallId":"4/call_a2_2"}""",
            """{"kind":"execute","name":"shell","rawInput":{"command":"id"},"sessionUpdate":"tool_call","status":"in_progress","title":"Run id","toolCallId":"6/call_a2_3"}""",
            """{"content":[{"content":{"text":"命令失败：权限不够😢","type":"text"},"type":"content"}],"sessionUpdate":"tool_call_update","status":"failed","toolCallId":"6/call_a2_3"}""",
            """{"content":{"text":"三件工具都回来了✅","type":"text"},"sessionUpdate":"agent_message_chunk"}""",
            """{"sessionUpdate":"compaction_update","compactionId":"compaction-42-1","status":"in_progress"}""",
            """{"sessionUpdate":"compaction_update","compactionId":"compaction-42-1","status":"failed","error":"摘要请求超时⏰"}""",
            """{"sessionUpdate":"notice","severity":"warning","title":"MCP 服务 甲 没接上🔌"}""",
        )
        const val PERMISSION = """{"sessionId":"$SID","toolCall":{"toolCallId":"6/call_1","status":"pending",
            "rawInput":{"command":"rm -rf /data/local/tmp/x","title":"删掉临时文件🗑","hazard":"high"}},
            "options":[{"optionId":"allow_once","name":"允许这一次✅","kind":"allow_once"},{"optionId":"reject","name":"拒绝","kind":"reject_once"}]}"""
        const val FORM = """{"sessionId":"$SID","toolCallId":"2/call_9","mode":"form","message":"几个问题🙂",
            "requestedSchema":{"type":"object","properties":{
            "q3":{"type":"string","title":"为什么？✅","description":"为什么？✅"},
            "q2_other":{"type":"string","title":"其他","description":"颜色"},
            "q1":{"type":"string","enum":["甲","乙"],"title":"选一个","description":"选一个"},
            "q2":{"type":"array","items":{"type":"string","enum":["红","绿","蓝"]},"title":"颜色","description":"颜色"},
            "q1_other":{"type":"string","title":"其他","description":"选一个"}}}}"""
    }
}
