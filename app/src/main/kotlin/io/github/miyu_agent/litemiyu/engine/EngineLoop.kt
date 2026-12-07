package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.acp.AcpEvent
import io.github.miyu_agent.litemiyu.acp.LoopApi
import io.github.miyu_agent.litemiyu.acp.RpcException
import io.github.miyu_agent.litemiyu.acp.notRunning
import io.github.miyu_agent.litemiyu.acp.startLoop
import io.github.miyu_agent.litemiyu.acp.stopLoop
import kotlinx.coroutines.launch

// Engine 里的循环、定时触发（docs/01 第二十节）和核心给人看的提示（第二十三节）。和 Engine.kt 是一个东西，只是分开放；线程的规矩同 Engine。

/**
 * 一个会话的循环、定时触发变了（`_litemiyu/session/loop`）：记在会话本身上（输入框上面那一格、抽屉上的标记、前台服务都读它）。
 * 不在内存里的会话不收（核心只在会话开好时补发，那时它在内存里）。核心退出时都清掉（[Engine] 的 onDisconnected：循环在核心里，
 * 核心没了跟着没了，docs/01 第二十节第七小节；核心的提示也是那一次运行的）。
 */
internal fun Engine.loopChanged(event: AcpEvent.Loop) {
    val chat = chatOf(event.sessionId) ?: return
    if (chat.session.loop == event.loop) return
    chat.session = chat.session.copy(loop = event.loop)
    markChanged()
    if (chat === shown()) throttle.poke()
}

/**
 * 核心给人看的一句提示（`_litemiyu/session/notice`）：记在那个会话上，正在看它时输入框上面出一条（[OpenSession.notices]）；同一句
 * （同 key 同字）只留一条，不同的几句各一条，点掉了的这次运行里不再出（同终端的提示框：弹一次）。
 */
internal fun Engine.coreNotice(event: AcpEvent.Notice) {
    val chat = chatOf(event.sessionId) ?: return
    val n = event.notice
    if (chat.dismissedNotices.contains(n.key to n.text)) return
    if (chat.session.notices.any { it.key == n.key && it.text == n.text }) return
    // key 是这一句的模板（核心 `mcp/limits.rs` 的 said）：两个 MCP 服务都超了是同一个 key、不同的两句（服务名不同），各留一张
    // （终端各弹一个提示框）；只认 key 换掉旧的会把前一个服务的那句丢掉
    chat.session = chat.session.copy(notices = chat.session.notices + n)
    if (chat === shown()) throttle.poke()
}

/** 点掉一条核心的提示。 */
fun Engine.dismissNotice(sessionId: String, key: String, text: String) {
    scope.launch {
        val chat = chatOf(sessionId) ?: return@launch
        chat.dismissedNotices += key to text
        val left = chat.session.notices.filterNot { it.key == key && it.text == text }
        if (left == chat.session.notices) return@launch
        chat.session = chat.session.copy(notices = left)
        if (chat === shown()) throttle.flushNow()
    }
}

/**
 * 停掉会话 [sessionId] 的循环、定时触发（输入框上面那一格点开的、通知上的「停止循环」；终端 `/loop off` 不问）。
 * 核心有 `_litemiyu/session/loop/stop`（能力号 ≥ 2）的当场停，在跑的这一轮照常跑完（同终端：`/loop off` 当场办），核心的回执照
 * `/loop` 的回执弹一下；状态通知（`loop: null`）照旧来，输入框上面那一格、抽屉、通知跟着没了。
 * 一轮在跑时打的 `/loop off` 也走这里（[SlashCommands.coreLine]）。
 * 旧的核心（能力号 1）发 `/loop off`：一轮在跑时照排着的话排着（核心的会话线程这时在跑这一轮，要等它结束才办；排在应用这头还能撤回）。
 */
fun Engine.stopLoop(sessionId: String, evenIfNone: Boolean = false) {
    scope.launch {
        val chat = chatOf(sessionId) ?: return@launch
        val id = chat.id ?: return@launch
        // 打的 `/loop off`（[evenIfNone]）没有循环时也问核心：照终端回「此会话没有循环。」
        if (chat.session.loop == null && !evenIfNone) return@launch
        val c = client ?: return@launch
        if (loopVersion >= LoopApi.STOP_VERSION) {
            try {
                val got = c.stopLoop(id)
                if (got.said.isNotEmpty()) _jobNotes.tryEmit(JobNote.Said(got.said))
            } catch (e: Exception) {
                _jobNotes.tryEmit(JobNote.Failed(e.message ?: e.javaClass.simpleName))
            }
            return@launch
        }
        if (chat.session.running || chat.session.reverting || !queues.of(id).isEmpty) {
            queues.add(id, LoopWords.OFF_LINE, emptyList())
            showQueue()
        } else {
            startTurn(chat, LoopWords.OFF_LINE)
        }
    }
}

/** 核心能当场停循环（[stopLoop] 不等这一轮结束）：详情里「这一轮结束以后停止」那一句只在不能时写。 */
val Engine.loopStopsNow: Boolean get() = loopVersion >= LoopApi.STOP_VERSION

/** 核心能在一轮在跑时当场开循环（[startLoopNow]，`loop` ≥ 3）；旧的核心照排着的话排着，这一轮完了交。 */
val Engine.loopStartsNow: Boolean get() = loopVersion >= LoopApi.START_VERSION

/**
 * 一轮在跑时打的 `/loop <要说的话>`（[text] 是整句）：当场开（`_litemiyu/session/loop/start`，docs/01 第三十一节；同终端在跑时敲 `/loop`，
 * `core/engine/looping.rs` 的 `land`）。你敲的那一句当场画进正文（同终端：敲下去当场出现在正文里；这一轮接下来的输出接在它后面，同重开以后
 * 重放的样子），回执照 `/loop` 的回执弹一下（docs/02 第二十三节：不进正文），循环那一格照状态通知出来。这一轮还有下一次请求的那一次带上它；
 * 没有的，这一轮完了核心接着开叫醒的一轮（`causes` 是空的，[woke] 不另画打头那一行）。
 * 核心说这时已经没有在跑的一轮了（`not_running`：正好这一轮完了）：照闲着的做法发 `/loop …`（应用这头还当它在跑的，排着、这一轮收尾时交）。
 * 别的错（读不懂、这个会话用不了循环）弹核心的话。
 */
fun Engine.startLoopNow(sessionId: String, text: String) {
    scope.launch {
        val chat = chatOf(sessionId) ?: return@launch
        val id = chat.id ?: return@launch
        val c = client ?: return@launch
        try {
            val got = c.startLoop(id, text.removePrefix("/loop").trim())
            if (chat.session.running) {
                // 你敲的那一句进正文：接在这一轮已经出的后面（这一轮的用时、收尾行照这一轮开始的时刻算）
                chat.transcript.typedInTurn(text)
                if (chat === shown()) throttle.flushNow()
            }
            if (got.said.isNotEmpty()) _jobNotes.tryEmit(JobNote.Said(got.said))
        } catch (e: RpcException) {
            if (!e.notRunning) return@launch run { _jobNotes.tryEmit(JobNote.Failed(e.message ?: e.javaClass.simpleName)) }
            if (!chat.session.running && !chat.session.reverting) startTurn(chat, text) else {
                queues.add(id, text, emptyList())
                showQueue()
            }
        } catch (e: Exception) {
            _jobNotes.tryEmit(JobNote.Failed(e.message ?: e.javaClass.simpleName))
        }
    }
}
