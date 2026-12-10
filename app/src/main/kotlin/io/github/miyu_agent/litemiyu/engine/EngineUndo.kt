package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.acp.AcpClient
import io.github.miyu_agent.litemiyu.acp.AcpEvent
import io.github.miyu_agent.litemiyu.acp.ContentBlock
import io.github.miyu_agent.litemiyu.acp.RpcException
import io.github.miyu_agent.litemiyu.acp.StopReason
import io.github.miyu_agent.litemiyu.acp.UndoResult
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// Engine 里撤回一轮的那几样（docs/01「撤回一轮」，docs/02 第十二节）：重新生成、编辑、撤回上一轮、刚发出去就打断。
// 都只动这一个会话；撤完以前这个会话里发的话排着（[OpenSession.reverting]）。和 Engine.kt 是一个东西，只是分开放。

/**
 * 撤回以后要放回输入框的（编辑、撤回上一轮、刚发就打断）：字、还在的图（本机文件）、文件；[lostPictures] 是没法放回去的图（文件已经
 * 不在了、没存成文件的）。[filesTouched]：撤掉的几轮里 AI 写过、改过文件或者执行过命令（撤回不会把文件改回去）；[jobs] 是一起停掉的后台任务。
 */
data class TakenBack(
    val sessionId: String,
    val text: String,
    val pictures: List<String>,
    val files: List<SentFile>,
    val lostPictures: Int,
    val filesTouched: Boolean,
    val jobs: Int,
)

/** 撤回、重新生成没成，或者重新生成时有图没带上：页面上说一句（[message] 是核心的原话）。 */
sealed interface UndoNote {
    val sessionId: String

    data class Failed(override val sessionId: String, val message: String) : UndoNote

    /** 重新生成：[lost] 张图已经不在了，没有带上。[filesTouched]、[jobs] 同 [TakenBack]。 */
    data class Redone(override val sessionId: String, val lost: Int, val filesTouched: Boolean, val jobs: Int) : UndoNote
}

/** 重新生成正在看的会话的最后一轮：撤回它，把开它的那句话（字和图）原样再发一次。 */
fun Engine.redo() {
    scope.launch {
        val chat = view
        val last = chat.transcript.snapshot().lastOrNull { it is ChatItem.User } as? ChatItem.User ?: return@launch
        revert(chat, last.turn ?: return@launch) { result, gone ->
            val back = spoken(result.prompt)
            _undoNotes.tryEmit(UndoNote.Redone(chat.id.orEmpty(), back.lost, touchedFiles(gone), result.jobs))
            startTurn(chat, back.text, back.attachments, back.inline, back.lost)
        }
    }
}

/**
 * 开始编辑正在看的会话里 [key] 那一句（终端 `/edit`：框里改、发送时才撤回，docs/02 第十四节第 2 条）：只记下来，什么都不撤。
 * [beforeText]、[beforeFiles] 是这时输入框里没发的草稿；已经在编辑别的一句的，留着最早的那一份草稿。交回这一句（字和附件由页面放进
 * 输入框），没有轮号、一轮在跑的交回 null。
 */
suspend fun Engine.startEdit(key: String, beforeText: String, beforeFiles: List<Attachment>): ChatItem.User? = withContext(dispatcher) {
    val chat = view
    if (chat.session.running || chat.session.reverting) return@withContext null
    val item = chat.transcript.snapshot().firstOrNull { it.key == key } as? ChatItem.User ?: return@withContext null
    val turn = item.turn ?: return@withContext null
    val was = chat.session.editing
    chat.session = chat.session.copy(editing = Editing(key, turn, was?.beforeText ?: beforeText, was?.beforeFiles ?: beforeFiles))
    publish()
    item
}

/** 取消编辑：什么都不变，交回开始编辑以前的草稿（页面放回输入框）。 */
suspend fun Engine.cancelEdit(): Editing? = withContext(dispatcher) {
    val chat = view
    val e = chat.session.editing ?: return@withContext null
    chat.session = chat.session.copy(editing = null)
    publish()
    e
}

/**
 * 编辑好了发出去：先撤回到那一句之前（它和它后面的），成了再把改过的 [text]、[attachments] 当一句新的发出去；撤掉的几轮改过文件、停了
 * 任务的照重做说一句（[UndoNote.Redone]）。撤不成的（核心回错，说核心的原话）交回 false，什么都不变，页面把字放回框里。
 * 一轮在跑（核心自己开的一轮）时照样问核心，核心说「在忙」。
 */
suspend fun Engine.sendEdit(text: String, attachments: List<Attachment>): Boolean = withContext(dispatcher) {
    val chat = view
    val e = chat.session.editing ?: return@withContext false
    revert(chat, e.turn, evenBusy = true) { result, gone ->
        chat.session = chat.session.copy(editing = null)
        _undoNotes.tryEmit(UndoNote.Redone(chat.id.orEmpty(), 0, touchedFiles(gone), result.jobs))
        // 这一轮开始了就交回（不等它答完）：当场跑到发出去那一下
        scope.launch(start = CoroutineStart.UNDISPATCHED) { startTurn(chat, text, attachments) }
    }
}

/**
 * 恢复最近一次撤回（终端 `/restore`，docs/01 第九节）：成了重新载入这个会话、原地换上（[reloadInPlace]），撤回时放回输入框的那句话交给页面
 * （[Restored]：框里还是它、没动过的一并收回）；核心说还能再恢复的，那一行留着。不成的说核心的原话，不能恢复了的那一行拿掉。
 */
fun Engine.restore() {
    scope.launch {
        val c = client ?: return@launch
        val chat = view
        val id = chat.id ?: return@launch
        val was = chat.session.restorable ?: return@launch
        if (chat.session.running || chat.session.reverting) return@launch
        chat.session = chat.session.copy(reverting = true)
        publish()
        val r = try {
            c.restore(id)
        } catch (e: RpcException) {
            _undoNotes.tryEmit(UndoNote.Failed(id, e.message.orEmpty()))
            if (e.dataString("reason") == "nothing_to_unrevert") chat.session = chat.session.copy(restorable = null)
            null
        } catch (e: Exception) {
            log("restore failed: $e")
            _undoNotes.tryEmit(UndoNote.Failed(id, e.message ?: e.toString()))
            null
        }
        chat.session = chat.session.copy(reverting = false)
        if (r == null) {
            publish()
            return@launch
        }
        _restored.tryEmit(Restored(id, was.putBack))
        val now = reloadInPlace(c, chat, id)
        if (r.more) now.session = now.session.copy(restorable = Restorable())
        if (now === view) publish()
        drain(now)
    }
}

/**
 * 恢复撤回以后照编号重新载入（核心不另发通知，[restore]）：历史重放进另一份（`chats` 里先指着它，重放的东西都进它），放完了原地换上：
 * 旧的内容一直留在屏幕上，不出「正在载入」，列表的位置照会话编号留着（每个会话一份）。重放的时候这个会话里发的话排着（[OpenSession.reverting]：
 * 旧的、重放进的那一份都占着，发的话照编号找到哪一份都排着，换上以后接着发）。
 * 载入不成的照平常的载入走（[load]：留在这个会话上、写核心的话）。交回现在的那一份。
 * [keep] 为真时（不出声地重起核心，[relaunched]）正在编辑的那一句、「已撤回 · 恢复」那一行照留（恢复以后这两样本来就没了）。
 *
 * 换上以前等重放的通知都进了新的那一份（[AcpClient.caughtUp]）：session/load 的回答由读线程直接交到这里，重放的通知走事件流；Engine 的线程
 * 在写出请求以后被占着时（负载高），等它空下来，回答已经在了、不挂起，排在后面的重放还没处理，这时换上就是空的一页，下一刻才补全
 * （帮手一百零八：EngineRelaunchTest 负载高时偶尔不过就是这个；EngineReplayOrderTest 造这个先后）。
 */
internal suspend fun Engine.reloadInPlace(c: AcpClient, chat: Chat, id: String, keep: Boolean = false, turns: Int = (chat.paging?.turns ?: 0) + PAGE_TURNS): Chat {
    val cwd = chat.session.cwd
    chat.session = chat.session.copy(reverting = true)
    val fresh = Chat(wallClock)
    fresh.session = if (keep) chat.session.copy(replaying = true)
    else chat.session.copy(replaying = true, restorable = null, editing = null)
    fresh.spoke = chat.spoke
    fresh.used = chat.used
    fresh.pendingRename = chat.pendingRename
    // 显示着的图还显示着（换上以后归新的这一份管，删会话时照旧删）
    fresh.shownPictures += chat.shownPictures
    chats[id] = fresh
    // 分段载入的：要手里那么多轮再加一段（看着的那几行还在，key 照核心的轮号，列表照 key 留位置）；多大都要（[RELOAD_BYTES]）
    val replay = replayFor(turns, RELOAD_BYTES)
    beforeLoad(fresh, replay)
    val s = try {
        c.loadSession(id, cwd, replay = replay)
    } catch (e: Exception) {
        log("reload $id after restore failed: $e")
        if (chats[id] === fresh) chats[id] = chat
        chat.session = chat.session.copy(reverting = false)
        load(c, chat, id, cwd)
        return chat
    }
    c.caughtUp()
    // 原来那一份手里比这次回来的还早的行接过来（核心一次最多给 MAX_TURNS 轮，[keepOlder]）
    if (replay != null) afterLoad(c, fresh, s, old = chat)
    fresh.session = fresh.session.copy(status = SessionStatus.Open, options = s.configOptions, preset = s.preset ?: fresh.session.preset, replaying = false, reverting = false)
    chats[id] = fresh
    if (view === chat) {
        view = fresh
        publishView()
    }
    markChanged()
    refreshTitle(c)
    return fresh
}

/** 恢复成了（[Engine.restore]）：撤回时放回输入框的是 [putBack]。 */
data class Restored(val sessionId: String, val putBack: String)

/** 撤回正在看的会话的上一轮（终端 `/undo`）：那句话放回输入框。 */
fun Engine.undoLast() {
    scope.launch {
        val chat = view
        revert(chat, null) { result, gone -> giveBack(chat, result, gone) }
    }
}

/**
 * session/prompt 的回答到了：记下轮号，收尾。停下时还没有任何输出的那一轮（[Chat.takeBack]）不画「已中断」，撤掉它、话放回输入框
 * （终端 `app/takeback.rs`、miyu-web `takeBackIfEnded`）；撤不成的照平常画「已中断」。
 */
internal fun Engine.promptFinished(chat: Chat, event: AcpEvent.PromptFinished) {
    val turn = event.turn
    turn?.let(chat.transcript::markTurn)
    val e = event.error
    val outcome = when {
        e != null -> TurnOutcome.Failed(e.message.orEmpty(), e.dataString("class"))
        event.stopReason == StopReason.CANCELLED -> TurnOutcome.Cancelled
        event.stopReason == StopReason.MAX_TURN_REQUESTS -> TurnOutcome.StepLimit
        else -> TurnOutcome.Done
    }
    val back = chat.takeBack && !chat.turnOutput && outcome == TurnOutcome.Cancelled && turn != null
    chat.takeBack = false
    if (!back) return finishTurn(chat, outcome)
    // 先占着（撤完以前发的话排着），再收尾：收尾时不画「已中断」，免得闪一下
    chat.session = chat.session.copy(reverting = true)
    finishTurn(chat, outcome, draw = false)
    scope.launch {
        chat.session = chat.session.copy(reverting = false)
        val ok = revert(chat, turn) { result, gone -> giveBack(chat, result, gone) }
        if (!ok) {
            chat.transcript.finishTurn(TurnOutcome.Cancelled, chat.turnModel)
            if (chat === view) throttle.flushNow()
        }
    }
}

/**
 * 撤回会话 [chat] 的第 [turn] 轮和它后面的（null：最后一轮），成了从开那一轮的那句话起去掉，再做 [then]。一轮在跑、正在撤的不做。
 * 没成的说一句（[UndoNote.Failed]），交回 false。
 */
private suspend fun Engine.revert(chat: Chat, turn: Long?, evenBusy: Boolean = false, then: suspend (UndoResult, List<ChatItem>) -> Unit): Boolean {
    val c = client ?: return false
    val id = chat.id ?: return false
    if ((chat.session.running && !evenBusy) || chat.session.reverting) return false
    chat.session = chat.session.copy(reverting = true)
    if (chat === view) throttle.flushNow()
    val result = try {
        c.undo(id, turn)
    } catch (e: RpcException) {
        _undoNotes.tryEmit(UndoNote.Failed(id, e.message.orEmpty()))
        null
    } catch (e: Exception) {
        log("undo failed: $e")
        _undoNotes.tryEmit(UndoNote.Failed(id, e.message ?: e.toString()))
        null
    }
    chat.session = chat.session.copy(reverting = false)
    if (result == null) {
        if (chat === view) throttle.flushNow()
        drain(chat)
        return false
    }
    val items = chat.transcript.snapshot()
    val from = UndoCut.from(items, result.turns.firstOrNull())
    val gone = from?.let(chat.transcript::dropFrom).orEmpty()
    if (chat === view) throttle.flushNow()
    markChanged()
    then(result, gone)
    // 撤完以前排着的话接着发（重新生成的那一句已经发出去了的，这里什么都不做）
    drain(chat)
    return true
}

/** 撤掉的话交给页面放回输入框（不在看的会话放进它的草稿）；撤回以后能恢复（[Restorable]，核心能恢复的）。 */
private fun Engine.giveBack(chat: Chat, result: UndoResult, gone: List<ChatItem>) {
    val back = spoken(result.prompt)
    val id = chat.id ?: return
    if ((_core.value as? CoreStatus.Ready)?.restore == true) {
        chat.session = chat.session.copy(restorable = Restorable(result.jobs, result.compactions, result.clears, back.text))
        if (chat === view) publish()
    }
    _takenBack.tryEmit(
        TakenBack(
            id,
            back.text,
            back.attachments.filterIsInstance<Attachment.Picture>().map { it.path },
            back.attachments.filterIsInstance<Attachment.File>().map { SentFile(it.name, it.path, it.size) },
            back.lost + back.inline.size,
            touchedFiles(gone),
            result.jobs,
        ),
    )
}

/** 撤回的回答里那句话（形状同重放）：字、还在的图和文件做成附件、带数据的图、已经不在的图的张数。 */
internal class Spoken(val text: String, val attachments: List<Attachment>, val inline: List<ToolPicture>, val lost: Int)

internal fun spoken(prompt: List<ContentBlock>, exists: (String) -> Boolean = { java.io.File(it).isFile }): Spoken {
    val text = StringBuilder()
    val attachments = ArrayList<Attachment>()
    val inline = ArrayList<ToolPicture>()
    var lost = 0
    for (b in prompt) {
        when (b) {
            is ContentBlock.Text -> text.append(b.text)
            is ContentBlock.Image -> inline += ToolPicture(b.data, b.mimeType)
            is ContentBlock.ResourceLink -> {
                val path = FileUris.path(b.uri)
                val image = b.mimeType?.startsWith("image/") == true
                when {
                    image && (path == null || b.size == null || !exists(path)) -> lost++
                    image -> attachments += Attachment.Picture(-1, path!!, b.mimeType, 0, 0, b.size!!)
                    path != null -> attachments += Attachment.File(-1, path, b.name, b.size ?: -1)
                }
            }
            // 本机文件的图只在发的时候有（核心交回来的不会是它）
            is ContentBlock.Resource, is ContentBlock.Unknown, is ContentBlock.ImageFile -> Unit
        }
    }
    return Spoken(text.toString(), attachments, inline, lost)
}

/** 撤掉的几轮里 AI 写过、改过文件，或者执行过命令（撤回不会把它们做过的改回去）。 */
internal fun touchedFiles(gone: List<ChatItem>): Boolean = gone.any { item ->
    item is ChatItem.Steps && item.steps.any {
        (it.kind == StepKind.EDIT || it.kind == StepKind.COMMAND) && !it.preparing && it.status != StepStatus.REFUSED
    }
}

/** 撤回以后从哪一行去掉（纯函数，测试用）。 */
internal object UndoCut {
    /**
     * 开第 [turn] 轮的那一句的 key：轮号对得上的那一句；对不上（斜杠命令开的一轮没有轮号）的，从最后一句往前，轮号是空的或者不比
     * [turn] 小的都算在撤掉的里面，取最前面的那一句。[turn] 是 null、一句都对不上的是 null。
     */
    fun from(items: List<ChatItem>, turn: Long?): String? {
        if (turn == null) return null
        val users = items.filterIsInstance<ChatItem.User>()
        users.firstOrNull { it.turn == turn }?.let { return it.key }
        var key: String? = null
        for (u in users.asReversed()) {
            val t = u.turn
            if (t != null && t < turn) break
            key = u.key
        }
        return key
    }
}
