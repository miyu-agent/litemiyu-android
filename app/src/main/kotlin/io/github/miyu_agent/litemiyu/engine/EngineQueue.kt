package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.acp.ConnectionClosedException
import io.github.miyu_agent.litemiyu.acp.ContentBlock
import io.github.miyu_agent.litemiyu.acp.RpcException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// Engine 里说一句和排队的那几个方法（docs/02 第七节第 4 条）：说一句、立即发送、撤回、一轮结束后接着发。和 Engine.kt 是一个东西，只是分开放
// （Engine.kt 不超过 400 行）；线程的规矩同 Engine：状态只在 scope 的那一条线程上改。

/**
 * 说一句（可以带附件，[attachments]；只有附件没有字也行）。有一轮在跑、或者前面还有排着的话时排进队里（[queue]），轮到了再发。
 * 会话没开成、核心不在时交回 false（什么都不做）。
 *
 * 核心报的命令（`/compact`、`/clear`、`/loop`，[SlashNotice.isCommand]）不和排着的话混：一轮在跑时 `/compact`、`/clear` 不排、交回 false
 * （终端拒 `turn_running`，页面先说了那一句，[SlashCommands.coreLine]）；闲着、排着的话停着（全部停下、核心退出以后）时直接交，排着的
 * 照旧停着（不并进这一句，[afterTurn] 也不接着发）。
 */
fun Engine.send(text: String, attachments: List<Attachment> = emptyList()): Boolean {
    val s = _open.value
    if ((text.isBlank() && attachments.isEmpty()) || s.status != SessionStatus.Open || _core.value !is CoreStatus.Ready) return false
    val command = attachments.isEmpty() && SlashNotice.isCommand(text, s.commands)
    if (command && SlashCommands.coreLine(text, s.commands, s.running || s.reverting, loopStopsNow = false) == CoreLine.REFUSE) return false
    scope.launch {
        // 发给页面上看着的那个会话（交出 open 以后又切走了的，照旧发给原来那个）
        val chat = chatOf(s.sessionId) ?: return@launch
        val id = chat.id ?: return@launch
        if (command && !chat.session.running && !chat.session.reverting) {
            startTurn(chat, text)
        } else if (chat.session.running || chat.session.reverting || !queues.of(id).isEmpty) {
            val stopped = queues.of(id).held == Hold.STOPPED
            queues.add(id, text, attachments)
            showQueue()
            // 空闲、队停着：核心退出过的再点发送就是接着发，从最前面那条起；全部停下以后的，排着的和这一句并成一句发（终端 `/stop`）。
            if (!chat.session.running && !chat.session.reverting) if (stopped) drainAll(chat) else drain(chat)
        } else {
            startTurn(chat, text, attachments)
        }
    }
    return true
}

/**
 * 「立即发送」（正在看的会话，终端的 `Ctrl+Enter`）：有一轮在跑就停下它，结束以后排着的一起发；没在跑（队停着）就马上发最前面那条，
 * 全部停下以后停着的一起发（[Hold.STOPPED]）。
 */
fun Engine.sendNow() {
    scope.launch {
        val chat = view
        val id = chat.id ?: return@launch
        if (queues.of(id).isEmpty) return@launch
        if (!chat.session.running) return@launch if (queues.of(id).held == Hold.STOPPED) drainAll(chat) else drain(chat)
        cancelTurn(id)
    }
}

/** 撤回排着的 [id]：交回它（字放回输入框、附件放回附件区）；已经发出去了的交回 null。 */
suspend fun Engine.withdraw(id: Long): Queued? = withContext(dispatcher) {
    val sid = view.id ?: return@withContext null
    queues.withdraw(sid, id).also { showQueue() }
}

/** 发会话 [chat] 排着的最前面那条（空闲、会话开着、核心在的时候）。 */
internal suspend fun Engine.drain(chat: Chat) {
    val id = chat.id ?: return
    if (chat.session.running || chat.session.reverting || chat.session.status != SessionStatus.Open || client == null || disconnected) return
    val next = queues.take(id) ?: return
    showQueue()
    startTurn(chat, next.text, next.attachments)
}

/** 正在看的会话的队交给页面。 */
internal fun Engine.showQueue() {
    val q = queues.of(view.id)
    if (q != _queue.value) _queue.value = q
}

/**
 * 一轮结束以后排着的话（照终端：`lm2-ui/src/core/engine/live/brake.rs` 的 `interrupt_now(send = true)`、`session.rs` 里「排着、还没被
 * 听到的话一轮接一轮开」）：
 * - 好好结束的（做完、到了步数上限）：接着发下一条（docs/02 第七节第 4 条，一次一条）。
 * - 被停下的（停止键、「立即发送」，终端的两下 `Esc`）、出错的：排着的接着发；终端里这时还没被听到的话一起进下一轮，这里也一样，
 *   排着的几条并成一句（中间空一行、附件接在一起）发出去。
 * - 核心退出了：留着、停着（[Hold.CORE_EXITED]），等人点发送或者撤回（核心不在，发不出去；终端里也是留着，下一轮跟着带上）。
 * - 全部停下的（`/stop`、「全部停止」，[Chat.holdAfterStop]）：不管这一轮怎么结束的，排着的留着不发（[Hold.STOPPED]），同终端 `/stop`。
 * - 排着的话本来就停着（停着的时候直接交的命令、核心自己开的一轮）：照旧停着。
 */
internal fun Engine.afterTurn(chat: Chat, outcome: TurnOutcome) {
    val id = chat.id ?: return
    // 这一轮跑着时人要改的名：先改（终端等到空当再改），再接着发排着的话
    val rename = chat.pendingRename.takeIf { outcome != TurnOutcome.CoreExited }?.also { chat.pendingRename = null }
    val stopped = chat.holdAfterStop.also { chat.holdAfterStop = false }
    when {
        outcome == TurnOutcome.CoreExited -> queues.hold(id, Hold.CORE_EXITED)
        stopped -> {
            queues.hold(id, Hold.STOPPED)
            rename?.let { scope.launch { renameNow(id, it) } }
        }
        // 排着的话停着时开的一轮（直接交的命令、核心自己开的一轮）结束了：排着的照旧停着，等人点「发送」、说下一句
        queues.of(id).held != null -> rename?.let { scope.launch { renameNow(id, it) } }
        else -> afterTurnGo(chat, id, outcome, rename)
    }
    showQueue()
}

private fun Engine.afterTurnGo(chat: Chat, id: String, outcome: TurnOutcome, rename: Retitle?) {
    when (outcome) {
        TurnOutcome.Done, TurnOutcome.StepLimit -> scope.launch { rename?.let { renameNow(id, it) }; drain(chat) }
        TurnOutcome.Cancelled, is TurnOutcome.Failed -> scope.launch { rename?.let { renameNow(id, it) }; drainAll(chat) }
        TurnOutcome.CoreExited -> Unit
    }
}

/** 排着的全部并成一句发出去（打断、出错以后，见 [afterTurn]）。 */
internal suspend fun Engine.drainAll(chat: Chat) {
    val id = chat.id ?: return
    if (chat.session.running || chat.session.reverting || chat.session.status != SessionStatus.Open || client == null || disconnected) return
    val all = queues.takeAll(id)
    if (all.isEmpty()) return
    showQueue()
    val text = all.map { it.text }.filter { it.isNotBlank() }.joinToString("\n\n")
    startTurn(chat, text, all.flatMap { it.attachments })
}

/**
 * 发一句、开始一轮（会话过期了先重接）。只在 [scope] 的线程上调；这个会话有一轮在跑时什么都不做。[inline] 是带数据的图（重新生成时
 * 没存成文件的那几张），[lost] 是没带上的图的张数（气泡里画「已经不在了」）。
 */
internal suspend fun Engine.startTurn(
    chat: Chat,
    text: String,
    attachments: List<Attachment> = emptyList(),
    inline: List<ToolPicture> = emptyList(),
    lost: Int = 0,
) {
    val c = client ?: return
    val id = chat.id ?: return
    if (chat.session.running) return
    val pictures = attachments.filterIsInstance<Attachment.Picture>().map { it.path }
    val files = attachments.filterIsInstance<Attachment.File>().map { SentFile(it.name, it.path, it.size) }
    chat.shownPictures += pictures
    // 核心列出来的斜杠命令（/compact、/clear）：不画你的那句话，结果画成一行系统说明（[SlashNotice]）
    // `/loop` 开循环的那一句照终端画成你说的话（[LoopWords]），停的那一句同 /compact
    val command = attachments.isEmpty() && inline.isEmpty() && SlashNotice.isCommand(text, chat.session.commands) && (!LoopWords.isLoop(text) || LoopWords.isOff(text))
    chat.transcript.userMessage(text, live = true, pictures = pictures, files = files, inline = inline, missing = lost, command = command)
    chat.turnOutput = false
    chat.takeBack = false
    chat.spoke = true
    // 开了新的一轮：之前的撤回不能恢复了（核心的规矩，docs/01 第九节）
    chat.session = chat.session.copy(running = true, turnStartedAt = wallClock(), retry = null, restorable = null)
    touch(chat)
    if (chat === view) throttle.flushNow()
    markChanged()
    startHeartbeat()
    // 后台还有在跑的不重接：session/close 会停下它们（核心那头关会话时停下这个会话的任务）。会话照旧过期，后台都停了以后的下一句再重接。
    if (chat.stale && chat.jobs.running == 0) {
        val why = reattach(c, chat)
        if (why != null) {
            // 重接不成（例如核心没有能用的模型了）：这一轮写出核心的话；会话还算过期，改好设置以后下一句再试。
            finishTurn(chat, TurnOutcome.Failed(why, null))
            return
        }
    }
    // 「未设置模型」（值是空的，docs/01 第三十四节）不当模型名写进旧核心的收尾行
    chat.turnModel = chat.session.model?.currentValue?.takeIf { it.isNotEmpty() }
    try {
        val blocks = try {
            PromptBlocks.build(text, attachments) + inline.map { ContentBlock.Image(it.data, it.mimeType) }
        } catch (e: java.io.IOException) {
            // 附件的文件没了（缓存被系统清掉、文件被删）：这一轮不发，写出原因。
            finishTurn(chat, TurnOutcome.Failed(e.message ?: e.toString(), Engine.ATTACHMENT_UNREADABLE))
            return
        }
        c.prompt(id, blocks)
    } catch (e: java.io.FileNotFoundException) {
        // 图的文件打不开（缓存被系统清掉、文件被删）：发之前先打开，打不开的这一行一个字都没写，这一轮不发，写出原因
        finishTurn(chat, TurnOutcome.Failed(e.message ?: e.toString(), Engine.ATTACHMENT_UNREADABLE))
    } catch (e: RpcException) {
        // 一轮出错：事件流里的 PromptFinished 带着这个错误，在那里收尾。
        log("prompt failed: ${e.code} ${e.message}")
    } catch (_: ConnectionClosedException) {
        // 连接断了：事件流里的 Disconnected 收尾。
    } catch (e: Exception) {
        // 回答的形状不对：没有 PromptFinished，在这里收尾。
        finishTurn(chat, TurnOutcome.Failed(e.message ?: e.toString(), null))
    }
}
