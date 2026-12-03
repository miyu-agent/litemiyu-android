package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.acp.FakePeer
import io.github.miyu_agent.litemiyu.acp.json
import kotlinx.coroutines.launch
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * 重做、编辑、撤回上一轮（docs/01「撤回一轮」，docs/02 第十二节）。假对端的回答照核心 AD-33 在模拟器上真实的收发（帮手三十六
 * `h36/walk/06-undo-last.json`、`08-undo-to-image.json`、`09`～`12` 的错误）：撤回的回答是 `{turns, prompt, undid}`，图是
 * `resource_link`（文件还在的带 `size`），session/prompt 的回答带 `_meta.litemiyu.turn`。
 */
class EngineUndoTest {
    @get:Rule
    val tmp = TemporaryFolder()

    /** 说一句并答完：回答带轮号 [turn]。 */
    private fun EngineHarness.talk(peer: FakePeer, text: String, answer: String, turn: Long, tool: Boolean = false) {
        assertTrue(engine.send(text))
        val p = peer.expect("session/prompt")
        if (tool) {
            peer.update("""{"sessionUpdate":"tool_call","toolCallId":"$turn/w1","title":"写入","name":"write","kind":"edit","status":"in_progress","rawInput":{"file_path":"/data/local/tmp/lma/h36/work/笔记📝.txt"}}""")
            peer.update("""{"sessionUpdate":"tool_call_update","toolCallId":"$turn/w1","status":"completed"}""")
        }
        peer.update("""{"sessionUpdate":"agent_message_chunk","content":{"type":"text","text":"$answer"}}""")
        peer.result(p.get("id"), json("""{"stopReason":"end_turn","_meta":{"litemiyu":{"turn":$turn}}}"""))
        awaitOpen("$text done") { !it.running && it.items.any { i -> i is ChatItem.User && i.turn == turn } }
    }

    private fun undoReply(turns: String, prompt: String, jobs: Int = 0) =
        json("""{"prompt":$prompt,"turns":$turns,"undid":{"clears":0,"compactions":0,"jobs":$jobs}}""")

    private fun users(s: OpenSession) = s.items.filterIsInstance<ChatItem.User>()

    @Test
    fun redoTakesBackTheLastTurnAndSendsTheSameWordsAgain() = harness { _ ->
        val peer = open()
        val notes = Recorder(engine._undoNotes)
        talk(peer, "第一句：你好😀", "你好👋", 2)
        talk(peer, "写文件✍️", "写好了✅", 8, tool = true)
        engine.redo()
        val undo = peer.expect("_litemiyu/session/undo")
        assertEquals(8, undo.getJSONObject("params").getInt("turn"))
        peer.result(undo.get("id"), undoReply("[8]", """[{"text":"写文件✍️","type":"text"}]"""))
        // 同一句原样重发，不带撤掉的那一轮
        val again = peer.expect("session/prompt")
        val blocks = again.getJSONObject("params").getJSONArray("prompt")
        assertEquals("写文件✍️", blocks.getJSONObject(0).getString("text"))
        assertEquals(1, blocks.length())
        val s = awaitOpen("redone") { it.running }
        assertEquals(listOf("第一句：你好😀", "写文件✍️"), users(s).map { it.text })
        assertFalse(s.items.toString().contains("写好了✅"))
        // 撤掉的那一轮写过文件：页面要说一句「文件不会被还原」
        val note = notes.next() as UndoNote.Redone
        assertTrue(note.filesTouched)
        assertEquals(0, note.lost)
        peer.result(again.get("id"), json("""{"stopReason":"end_turn","_meta":{"litemiyu":{"turn":14}}}"""))
        val done = awaitOpen("again done") { !it.running }
        assertEquals(14L, users(done).last().turn)
    }

    @Test
    fun redoSendsPicturesAgainAsImagesAndSaysWhichAreGone() = harness { _ ->
        val peer = open()
        val notes = Recorder(engine._undoNotes)
        talk(peer, "看这张图🖼️", "是一只猫🐱", 5)
        val pic = tmp.newFile("image-1.png").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        engine.redo()
        val undo = peer.expect("_litemiyu/session/undo")
        peer.result(
            undo.get("id"),
            undoReply(
                "[5]",
                """[{"text":"看这张图🖼️","type":"text"},
                   {"mimeType":"image/png","name":"image-1.png","size":3,"type":"resource_link","uri":"file://${pic.path}"},
                   {"mimeType":"image/png","name":"image-2.png","type":"resource_link","uri":"file:///data/gone/image-2.png"}]""",
            ),
        )
        val again = peer.expect("session/prompt").getJSONObject("params").getJSONArray("prompt")
        assertEquals("text", again.getJSONObject(0).getString("type"))
        // 还在的那张照文件读出来按图片块发（核心收 resource_link 只当成路径的字）
        assertEquals("image", again.getJSONObject(1).getString("type"))
        assertEquals("AQID", again.getJSONObject(1).getString("data"))
        assertEquals(2, again.length())
        val s = awaitOpen("redone") { it.running }
        val u = users(s).last()
        assertEquals(listOf(pic.path), u.pictures)
        assertEquals(1, u.missing)
        val note = notes.next() as UndoNote.Redone
        assertEquals(1, note.lost)
    }

    @Test
    fun undoLastPutsTheWordsBackWithPicturesAndCanBeRestored() = harness { _ ->
        extraCaps = mapOf("undo" to 1, "restore" to 1)
        val peer = open()
        val backs = Recorder(engine._takenBack)
        val restored = Recorder(engine._restored)
        talk(peer, "看这张图🖼️", "猫🐱", 5)
        val pic = tmp.newFile("cat.png").apply { writeBytes(byteArrayOf(9)) }
        engine.undoLast()
        val undo = peer.expect("_litemiyu/session/undo")
        assertFalse(undo.getJSONObject("params").has("turn"))
        peer.result(undo.get("id"), json("""{"prompt":[{"text":"看这张图🖼️","type":"text"},{"mimeType":"image/png","name":"cat.png","size":1,"type":"resource_link","uri":"file://${pic.path}"}],"turns":[5],"undid":{"clears":0,"compactions":1,"jobs":2}}"""))
        val back = backs.next()
        assertEquals("看这张图🖼️", back.text)
        assertEquals(listOf(pic.path), back.pictures)
        val s = awaitOpen("gone") { it.items.isEmpty() && !it.reverting }
        // 撤回以后能恢复：那一行写停了几个任务、撤了几次压缩
        assertEquals(Restorable(jobs = 2, compactions = 1, clears = 0, putBack = "看这张图🖼️"), s.restorable)
        engine.restore()
        val r = peer.expect("_litemiyu/session/restore")
        peer.result(r.get("id"), json("""{"turn":5,"more":false}"""))
        // 核心不另发通知：重新载入画回来
        val load = peer.expect("session/load")
        peer.update("""{"sessionUpdate":"user_message_chunk","content":{"type":"text","text":"看这张图🖼️"},"_meta":{"litemiyu":{"turn":5}}}""")
        peer.update("""{"sessionUpdate":"agent_message_chunk","content":{"type":"text","text":"猫🐱"}}""")
        peer.result(load.get("id"), JSONObject().put("configOptions", EngineHarness.OPTIONS))
        val again = awaitOpen("restored") { it.items.any { i -> i is ChatItem.User && i.turn == 5L } && !it.replaying }
        assertNull(again.restorable)
        assertEquals("看这张图🖼️", restored.next().putBack)
    }

    @Test
    fun restoreSwapsTheReplayInPlaceWithoutShowingLoading() = harness { _ ->
        extraCaps = mapOf("undo" to 1, "restore" to 1)
        val peer = open()
        talk(peer, "第一句：你好😀", "你好👋", 2)
        talk(peer, "第二句🙂", "好的✅", 3)
        engine.undoLast()
        val undo = peer.expect("_litemiyu/session/undo")
        peer.result(undo.get("id"), json("""{"prompt":[{"text":"第二句🙂","type":"text"}],"turns":[3],"undid":{"clears":0,"compactions":0,"jobs":0}}"""))
        awaitOpen("undone") { it.items.count { i -> i is ChatItem.User } == 1 && it.restorable != null && !it.reverting }
        engine.restore()
        val r = peer.expect("_litemiyu/session/restore")
        peer.result(r.get("id"), json("""{"turn":3,"more":false}"""))
        val load = peer.expect("session/load")
        // 重放的时候屏幕上还是原来的：会话开着、不在载入、第一轮还在（不清空、不出「正在载入」）；这时发的话排着
        peer.update("""{"sessionUpdate":"user_message_chunk","content":{"type":"text","text":"第一句：你好😀"},"_meta":{"litemiyu":{"turn":2}}}""")
        peer.update("""{"sessionUpdate":"agent_message_chunk","content":{"type":"text","text":"你好👋"}}""")
        val during = engine.open.value
        assertEquals(SessionStatus.Open, during.status)
        assertFalse(during.replaying)
        assertEquals(listOf("第一句：你好😀"), during.items.filterIsInstance<ChatItem.User>().map { it.text })
        assertTrue(during.reverting)
        peer.update("""{"sessionUpdate":"user_message_chunk","content":{"type":"text","text":"第二句🙂"},"_meta":{"litemiyu":{"turn":3}}}""")
        peer.update("""{"sessionUpdate":"agent_message_chunk","content":{"type":"text","text":"好的✅"}}""")
        peer.result(load.get("id"), JSONObject().put("configOptions", EngineHarness.OPTIONS))
        // 放完了一次换上：两轮都在，key 和原来的一样（列表照 key 认住位置）
        val after = awaitOpen("swapped") { it.items.count { i -> i is ChatItem.User } == 2 && !it.reverting }
        assertEquals(listOf("u1", "u2"), after.items.filterIsInstance<ChatItem.User>().map { it.key })
        assertNull(after.restorable)
    }

    @Test
    fun aNewTurnEndsTheChanceToRestoreAndRefusalsAreSaid() = harness { _ ->
        extraCaps = mapOf("undo" to 1, "restore" to 1)
        val peer = open()
        val notes = Recorder(engine._undoNotes)
        talk(peer, "第一句😀", "一", 2)
        engine.undoLast()
        peer.result(peer.expect("_litemiyu/session/undo").get("id"), undoReply("[2]", """[{"text":"第一句😀","type":"text"}]"""))
        awaitOpen("undone") { it.restorable != null }
        talk(peer, "换个说法🍎", "好", 7)
        assertNull(engine.open.value.restorable)
        // 核心说没有可恢复的（别处又说了话）：说核心的原话，那一行拿掉
        engine.undoLast()
        peer.result(peer.expect("_litemiyu/session/undo").get("id"), undoReply("[7]", """[{"text":"换个说法🍎","type":"text"}]"""))
        awaitOpen("undone2") { it.restorable != null }
        engine.restore()
        val r = peer.expect("_litemiyu/session/restore")
        peer.error(r.get("id"), -32600, "没有可恢复的撤回", json("""{"reason":"nothing_to_unrevert"}"""))
        assertEquals("没有可恢复的撤回", (notes.next() as UndoNote.Failed).message)
        awaitOpen("row gone") { it.restorable == null && !it.reverting }
    }

    @Test
    fun editingAsksNothingUntilSentAndCancelChangesNothing() = harness { _ ->
        val peer = open()
        talk(peer, "第一句😀", "一", 2)
        talk(peer, "第二句🍎", "二", 5)
        val second = users(engine.open.value)[1]
        val got = kotlinx.coroutines.runBlocking { engine.startEdit(second.key, "没发的草稿📝", emptyList()) }
        assertEquals("第二句🍎", got?.text)
        val s = awaitOpen("editing") { it.editing != null }
        assertEquals(Editing(second.key, 5, "没发的草稿📝", emptyList()), s.editing)
        // 点了编辑什么都不撤
        peer.expectNothing()
        val e = kotlinx.coroutines.runBlocking { engine.cancelEdit() }
        assertEquals("没发的草稿📝", e?.beforeText)
        val after = awaitOpen("cancelled") { it.editing == null }
        assertEquals(listOf("第一句😀", "第二句🍎"), users(after).map { it.text })
        peer.expectNothing()
    }

    @Test
    fun sendingAnEditTakesBackFromThatSentenceThenSendsTheNewWords() = harness { _ ->
        val peer = open()
        val notes = Recorder(engine._undoNotes)
        talk(peer, "第一句😀", "一", 2)
        talk(peer, "第二句🍎", "二", 5, tool = true)
        talk(peer, "第三句🚀", "三", 9)
        val second = users(engine.open.value)[1]
        kotlinx.coroutines.runBlocking { engine.startEdit(second.key, "", emptyList()) }
        var ok: Boolean? = null
        val job = Thread { ok = kotlinx.coroutines.runBlocking { engine.sendEdit("第二句改过了🍊", emptyList()) } }.apply { start() }
        val undo = peer.expect("_litemiyu/session/undo")
        assertEquals(5, undo.getJSONObject("params").getInt("turn"))
        peer.result(undo.get("id"), undoReply("[5, 9]", """[{"text":"第二句🍎","type":"text"}]""", jobs = 1))
        val p = peer.expect("session/prompt")
        assertEquals("第二句改过了🍊", p.getJSONObject("params").getJSONArray("prompt").getJSONObject(0).getString("text"))
        job.join(3000)
        assertEquals(true, ok)
        val s = awaitOpen("resent") { it.running }
        assertNull(s.editing)
        assertEquals(listOf("第一句😀", "第二句改过了🍊"), users(s).map { it.text })
        val note = notes.next() as UndoNote.Redone
        assertTrue(note.filesTouched)
        assertEquals(1, note.jobs)
        peer.result(p.get("id"), json("""{"stopReason":"end_turn","_meta":{"litemiyu":{"turn":12}}}"""))
        awaitOpen("done") { !it.running }
    }

    @Test
    fun aRefusedEditSendsNothingAndKeepsEditing() = harness { _ ->
        val peer = open()
        val notes = Recorder(engine._undoNotes)
        talk(peer, "第一句😀", "一", 2)
        val first = users(engine.open.value)[0]
        kotlinx.coroutines.runBlocking { engine.startEdit(first.key, "", emptyList()) }
        var ok: Boolean? = null
        val job = Thread { ok = kotlinx.coroutines.runBlocking { engine.sendEdit("改过的🍊", emptyList()) } }.apply { start() }
        val undo = peer.expect("_litemiyu/session/undo")
        peer.error(undo.get("id"), -32600, "还在忙", json("""{"reason":"busy"}"""))
        job.join(3000)
        assertEquals(false, ok)
        assertEquals("还在忙", (notes.next() as UndoNote.Failed).message)
        val s = awaitOpen("kept") { !it.reverting }
        assertEquals(first.key, s.editing?.key)
        assertEquals(listOf("第一句😀"), users(s).map { it.text })
        peer.expectNothing()
    }

    @Test
    fun nothingIsAskedWhileATurnRunsAndCoreRefusalsAreSaid() = harness { _ ->
        val peer = open()
        val notes = Recorder(engine._undoNotes)
        talk(peer, "第一句😀", "一", 2)
        assertTrue(engine.send("慢一点🐢"))
        val slow = peer.expect("session/prompt")
        awaitOpen("running") { it.running }
        // 在跑的时候：不发撤回（界面上按钮也藏着）
        engine.redo()
        engine.undoLast()
        peer.expectNothing()
        peer.result(slow.get("id"), json("""{"stopReason":"end_turn","_meta":{"litemiyu":{"turn":21}}}"""))
        awaitOpen("idle") { !it.running }
        // 核心回错（照 h36/walk/09 的 unknown_turn）：什么都不删，说核心的原话
        engine.redo()
        val undo = peer.expect("_litemiyu/session/undo")
        peer.error(undo.get("id"), -32602, "这一轮已经撤回了，或者撤不到它", json("""{"field":"turn","reason":"unknown_turn"}"""))
        val note = notes.next() as UndoNote.Failed
        assertEquals("这一轮已经撤回了，或者撤不到它", note.message)
        val s = awaitOpen("kept") { !it.reverting }
        assertEquals(2, users(s).size)
        peer.expectNothing()
    }

    @Test
    fun undoLastFindsTheTurnOpenedByASlashCommand() {
        // /clear 开的一轮没有轮号（核心不给）：照轮号认不出时，从最后一句往前把没有轮号的、轮号不小的都算进去
        val items = listOf(
            ChatItem.User("u1", "第一句😀", 0, turn = 2),
            ChatItem.Footer("f1", 1, null, 1, TurnOutcome.Done),
            ChatItem.User("u2", "/clear", 0),
            ChatItem.Notice("n0", "上下文已清空。"),
        )
        assertEquals("u2", UndoCut.from(items, 24))
        assertEquals("u1", UndoCut.from(items, 2))
        assertNull(UndoCut.from(items, null))
    }

    @Test
    fun onlyTheSessionItBelongsToChanges() = harness { _ ->
        val peer = open()
        val backs = Recorder(engine._takenBack)
        talk(peer, "甲：第一句😀", "一", 2)
        val a = EngineHarness.SID
        engine.undoLast()
        val undo = peer.expect("_litemiyu/session/undo")
        // 撤回在路上时切到另一个会话：回答到了只动甲，放回的话记在甲名下
        engine.newSession()
        val new = peer.expect("session/new")
        peer.result(new.get("id"), JSONObject().put("sessionId", "01a23800-0000-7000-8000-00000000000b").put("configOptions", EngineHarness.OPTIONS))
        awaitOpen("b") { it.sessionId != a && it.status == SessionStatus.Open }
        peer.result(undo.get("id"), undoReply("[2]", """[{"text":"甲：第一句😀","type":"text"}]"""))
        val back = backs.next()
        assertEquals(a, back.sessionId)
        assertTrue(engine.open.value.items.isEmpty())
    }

    @Test
    fun turnRulesFollowSaidJs() {
        val items = listOf(
            ChatItem.User("u1", "一😀", 0, turn = 2),
            ChatItem.Footer("f1", 1, null, 1, TurnOutcome.Done),
            ChatItem.User("u2", "二🍎", 0, turn = 5),
            ChatItem.Footer("f2", 1, null, 1, TurnOutcome.Failed("HTTP 500", null)),
        )
        assertEquals(setOf("u1", "u2"), TurnRules.editable(items))
        // 重做只有最新的一轮有（出错的一轮也有）
        assertEquals("f2", TurnRules.redoFooter(items))
        // 核心自己开的一轮撤不了，它前面的也够不着
        val woke = items + ChatItem.Woke("w3", listOf("后台命令完成 · 睡三秒😴 · 3s")) + ChatItem.Footer("f3", 1, null, 1, TurnOutcome.Done)
        assertEquals(emptySet<String>(), TurnRules.editable(woke))
        assertNull(TurnRules.redoFooter(woke))
        // 还在跑的最后一轮（没有脚注）没有重做
        assertNull(TurnRules.redoFooter(items + ChatItem.User("u3", "三🚀", 0)))
    }

    @Test
    fun spokenSplitsWordsPicturesAndFiles() {
        val there = File(tmp.root, "a.png").apply { writeBytes(byteArrayOf(1)) }
        val s = spoken(
            listOf(
                io.github.miyu_agent.litemiyu.acp.ContentBlock.Text("看图🖼️"),
                io.github.miyu_agent.litemiyu.acp.ContentBlock.ResourceLink("file://${there.path}", "a.png", "image/png", 1),
                io.github.miyu_agent.litemiyu.acp.ContentBlock.ResourceLink("file:///x/gone.png", "gone.png", "image/png", null),
                io.github.miyu_agent.litemiyu.acp.ContentBlock.ResourceLink("file:///w/附件/表格📊.csv", "表格📊.csv", "text/csv", 10),
                io.github.miyu_agent.litemiyu.acp.ContentBlock.Image("AQID", "image/png"),
            ),
        )
        assertEquals("看图🖼️", s.text)
        assertEquals(1, s.lost)
        assertEquals(1, s.inline.size)
        assertEquals(listOf(there.path, "/w/附件/表格📊.csv"), s.attachments.map { it.path })
    }
}

/** 收一条 SharedFlow（不重放的）发出来的每一样：先订上再动手，免得漏掉。 */
class Recorder<T : Any>(flow: kotlinx.coroutines.flow.MutableSharedFlow<T>) {
    private val got = java.util.concurrent.LinkedBlockingQueue<T>()
    private val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Default)

    init {
        scope.launch { flow.collect { got.put(it) } }
        val until = System.currentTimeMillis() + 2000
        while (flow.subscriptionCount.value == 0 && System.currentTimeMillis() < until) Thread.sleep(5)
    }

    fun next(seconds: Long = 3): T = checkNotNull(got.poll(seconds, java.util.concurrent.TimeUnit.SECONDS)) { "nothing emitted" }
}
