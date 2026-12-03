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
    fun editTheLastWordsPutsThemBackWithPictures() = harness { _ ->
        val peer = open()
        val backs = Recorder(engine._takenBack)
        talk(peer, "看这张图🖼️", "猫🐱", 5)
        val pic = tmp.newFile("cat.png").apply { writeBytes(byteArrayOf(9)) }
        val key = users(engine.open.value).last().key
        engine.edit(key)
        val undo = peer.expect("_litemiyu/session/undo")
        assertEquals(5, undo.getJSONObject("params").getInt("turn"))
        peer.result(undo.get("id"), undoReply("[5]", """[{"text":"看这张图🖼️","type":"text"},{"mimeType":"image/png","name":"cat.png","size":1,"type":"resource_link","uri":"file://${pic.path}"}]"""))
        val back = backs.next()
        assertEquals(EngineHarness.SID, back.sessionId)
        assertEquals("看这张图🖼️", back.text)
        assertEquals(listOf(pic.path), back.pictures)
        assertFalse(back.filesTouched)
        val s = awaitOpen("gone") { it.items.isEmpty() && !it.reverting }
        assertFalse(s.running)
        peer.expectNothing()
    }

    @Test
    fun editAnEarlierSentenceTakesBackEverythingAfterIt() = harness { _ ->
        val peer = open()
        val backs = Recorder(engine._takenBack)
        talk(peer, "第一句😀", "一", 2)
        talk(peer, "第二句🍎", "二", 5, tool = true)
        talk(peer, "第三句🚀", "三", 9)
        val second = users(engine.open.value)[1]
        engine.edit(second.key)
        val undo = peer.expect("_litemiyu/session/undo")
        assertEquals(5, undo.getJSONObject("params").getInt("turn"))
        peer.result(undo.get("id"), undoReply("[5, 9]", """[{"text":"第二句🍎","type":"text"}]""", jobs = 1))
        val back = backs.next()
        assertEquals("第二句🍎", back.text)
        assertTrue(back.filesTouched)
        assertEquals(1, back.jobs)
        val s = awaitOpen("cut") { it.items.none { i -> i is ChatItem.User && i.text == "第三句🚀" } }
        assertEquals(listOf("第一句😀"), users(s).map { it.text })
        assertTrue(s.items.last() is ChatItem.Footer)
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
        engine.edit(users(engine.open.value).last().key)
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
