package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.acp.FakePeer
import io.github.miyu_agent.litemiyu.acp.json
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import kotlin.io.encoding.Base64

/**
 * 带附件的话（docs/02 第七节第 6 条）：图片和文件拼成内容块交给核心；只有图也能发；排队的话带着附件，撤回时附件一起回来；
 * 附件的文件没了这一轮不发；换会话时列表里的图交出去删掉；工具结果里的图记进那一步。
 */
class EngineAttachTest {
    private val dir: File = Files.createTempDirectory("attach-test").toFile()

    private fun picture(id: Long, bytes: ByteArray = byteArrayOf(1, 2, 3, id.toByte())): Attachment.Picture {
        val f = File(dir, "pic-$id.jpg")
        f.writeBytes(bytes)
        return Attachment.Picture(id, f.path, "image/jpeg", 2048, 1536, bytes.size.toLong())
    }

    private fun JSONObject.blocks() = getJSONObject("params").getJSONArray("prompt")

    private fun FakePeer.endTurn(prompt: JSONObject) = result(prompt.get("id"), json("""{"stopReason":"end_turn"}"""))

    @Test
    fun picturesAndFilesGoOutAsContentBlocksAndShowInTheBubble() = harness { h ->
        run {
            val peer = open()
            val pic = picture(1)
            val doc = Attachment.File(2, "${EngineHarness.WORK}/附件/说明 🙂.txt", "说明 🙂.txt", 12, "第一行🙂")
            assertTrue(engine.send("看看这两样🙂", listOf(pic, doc)))
            val prompt = peer.expect("session/prompt")
            val blocks = prompt.blocks()
            assertEquals(3, blocks.length())
            assertEquals("看看这两样🙂", blocks.getJSONObject(0).getString("text"))
            assertEquals("file://${EngineHarness.WORK}/附件/说明 🙂.txt", blocks.getJSONObject(1).getJSONObject("resource").getString("uri"))
            assertEquals("第一行🙂", blocks.getJSONObject(1).getJSONObject("resource").getString("text"))
            assertEquals("image", blocks.getJSONObject(2).getString("type"))
            assertEquals(listOf<Byte>(1, 2, 3, 1), Base64.Default.decode(blocks.getJSONObject(2).getString("data")).toList())
            val user = awaitOpen("bubble") { s -> s.items.any { it is ChatItem.User } }.items.filterIsInstance<ChatItem.User>().single()
            assertEquals(listOf(pic.path), user.pictures)
            assertEquals(1, user.images)
            assertEquals(listOf(SentFile("说明 🙂.txt", doc.path, 12)), user.files)
            peer.endTurn(prompt)
            awaitOpen("idle") { !it.running }
        }
    }

    @Test
    fun aMessageWithOnlyAPictureIsSentAndBlankWithNothingIsNot() = harness { h ->
        run {
            val peer = open()
            assertFalse(engine.send("   "))
            assertTrue(engine.send("", listOf(picture(3))))
            val blocks = peer.expect("session/prompt").blocks()
            assertEquals(1, blocks.length())
            assertEquals("image/jpeg", blocks.getJSONObject(0).getString("mimeType"))
        }
    }

    @Test
    fun queuedMessagesKeepTheirAttachmentsAndGiveThemBackWhenWithdrawn() = harness { h ->
        run {
            val peer = open()
            assertTrue(engine.send("第一句"))
            val first = peer.expect("session/prompt")
            awaitOpen("running") { it.running }
            val a = picture(4)
            val b = picture(5)
            assertTrue(engine.send("带图排队", listOf(a)))
            assertTrue(engine.send("撤回我🙂", listOf(b)))
            val q = await("queued", read = { engine.queue.value }) { it.items.size == 2 }
            assertEquals(listOf(a), q.items[0].attachments)
            val back = runBlocking { engine.withdraw(q.items[1].id) }
            assertEquals("撤回我🙂", back?.text)
            assertEquals(listOf(b), back?.attachments)
            peer.endTurn(first)
            val second = peer.expect("session/prompt").blocks()
            assertEquals("带图排队", second.getJSONObject(0).getString("text"))
            assertEquals("image", second.getJSONObject(1).getString("type"))
        }
    }

    @Test
    fun aMissingAttachmentFileFailsTheTurnWithoutSending() = harness { h ->
        run {
            val peer = open()
            val gone = Attachment.Picture(6, File(dir, "被清掉了.jpg").path, "image/jpeg", 10, 10, 3)
            assertTrue(engine.send("图呢", listOf(gone)))
            val footer = awaitOpen("failed") { s -> s.items.any { it is ChatItem.Footer } }.items.filterIsInstance<ChatItem.Footer>().single()
            val outcome = footer.outcome as TurnOutcome.Failed
            assertEquals(Engine.ATTACHMENT_UNREADABLE, outcome.errorClass)
            assertEquals(AttachProblem.UNREADABLE, AttachProblem.of(outcome.message, outcome.errorClass))
            peer.expectNothing()
        }
    }

    @Test
    fun picturesShownInTheListStayWhileTheSessionIsKeptAndAreHandedBackWhenItIsDeleted() = harness { h ->
        run {
            val peer = open()
            val pic = picture(7)
            assertTrue(engine.send("一张", listOf(pic)))
            peer.endTurn(peer.expect("session/prompt"))
            awaitOpen("idle") { !it.running }
            assertTrue(discarded.isEmpty())
            // 换到新会话：原来那个留在内存里（切回去还要显示），图不删，也不关它
            engine.newSession()
            val new = peer.expect("session/new")
            peer.result(new.get("id"), JSONObject().put("sessionId", "second").put("configOptions", EngineHarness.OPTIONS))
            awaitOpen("second") { it.sessionId == "second" }
            peer.expectNothing()
            assertTrue(discarded.isEmpty())
            // 删掉原来那个：图交回去删
            engine.deleteSession(EngineHarness.SID)
            peer.expect("session/close").let { peer.result(it.get("id"), JSONObject()) }
            peer.expect("session/delete").let { peer.result(it.get("id"), JSONObject()) }
            await<List<String>>("discarded", read = { discarded.toList() }) { it == listOf(pic.path) }
        }
    }

    @Test
    fun picturesInToolResultsAreKeptOnTheStep() = harness { h ->
        run {
            val peer = open()
            assertTrue(engine.send("画个图"))
            val prompt = peer.expect("session/prompt")
            peer.update("""{"sessionUpdate":"tool_call","toolCallId":"3/c1","title":"Run plot","name":"shell","kind":"execute","status":"in_progress","rawInput":{"command":"python3 plot.py"}}""")
            peer.update(
                """{"sessionUpdate":"tool_call_update","toolCallId":"3/c1","status":"completed","content":[
                   {"type":"content","content":{"type":"text","text":"画好了🙂"}},
                   {"type":"content","content":{"type":"image","mimeType":"image/png","data":"iVBORw0KGgo="}}]}""",
            )
            peer.endTurn(prompt)
            val steps = awaitOpen("step done") { s ->
                s.items.filterIsInstance<ChatItem.Steps>().any { st -> st.steps.any { it.status == StepStatus.DONE } }
            }.items.filterIsInstance<ChatItem.Steps>().single().steps.single()
            assertEquals("画好了🙂", steps.text)
            assertEquals(listOf(ToolPicture("iVBORw0KGgo=", "image/png")), steps.pictures)
        }
    }
}
