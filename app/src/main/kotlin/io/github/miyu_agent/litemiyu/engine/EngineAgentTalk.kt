package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.acp.AgentTalkApi
import io.github.miyu_agent.litemiyu.acp.ContentBlock
import io.github.miyu_agent.litemiyu.acp.Job
import io.github.miyu_agent.litemiyu.acp.RpcException
import io.github.miyu_agent.litemiyu.acp.SessionUpdate
import io.github.miyu_agent.litemiyu.acp.agentStopped
import io.github.miyu_agent.litemiyu.acp.interruptAgent
import io.github.miyu_agent.litemiyu.acp.replayedWokeOf
import io.github.miyu_agent.litemiyu.acp.sayToAgent
import kotlinx.coroutines.launch

// Engine 里切进子代理以后往它说话、打断它这一轮（docs/01 第三十节，核心 `agents` ≥ 2；界面 docs/02 第二十一节）。照终端：看着子会话时
// 输入框里说的话、打断交给它（`lm2-ui` 的 `core/engine/viewing.rs` 的 `for_kid`）；说的话核心排、核心带上。
// 和 Engine.kt 是一个东西，只是分开放；线程的规矩同 Engine。

/**
 * 往正在看的子代理说的一句：[queued] 是说的时候它这一轮在跑（核心排着，等它下一次请求带上；页面上列在输入框上面「排着的话」里）；
 * 闲着时说的叫醒它开一轮，核心回了就画进它的对话（[drawn]）。核心带上的那一刻推一条同样原话的 `user_message_chunk`
 * （[heardByAgent]）：排着的这时才进对话，已经画了的那一条不再画（[echoed]）。
 */
internal class SaidToAgent(val id: Long, val text: String, val queued: Boolean) {
    var drawn = false
    var echoed = false
}

/** 列表里的这个子代理能不能说话：核心有这一样（`agents` ≥ 2）、它 `talkable`。旧的核心、停了的、以前的运行里派的不能（只读）。 */
internal fun Engine.talkable(item: Job): Boolean = agentsVersion >= AgentTalkApi.VERSION && item.talkable == true

/** 核心能往子代理说话、打断（`agents` ≥ 2）：不能说话的子代理那一页写「已经停了」，旧的核心写「只能查看」（ChatAgents.kt）。 */
val Engine.canTalkToAgents: Boolean get() = agentsVersion >= AgentTalkApi.VERSION

private var saidIds = 1L

/**
 * 往正在看的子代理说一句（子代理那一页的发送键）：只发字。交回 false 的（没在看、不能说话、空的）什么都不做，字留在框里。
 * 核心拒了的（停了、叫不起来的回 `session_stopped`）字放回输入框（[takenBack]）、弹核心的话，输入框换成只读的那一条。
 */
fun Engine.sayToAgent(text: String): Boolean {
    val agent = _open.value.agent ?: return false
    if (!agent.talkable || text.isBlank() || _core.value !is CoreStatus.Ready) return false
    scope.launch {
        val p = peek?.takeIf { it.info.parent == agent.parent && it.info.job == agent.job } ?: return@launch
        val c = client ?: return@launch
        val said = SaidToAgent(saidIds++, text, queued = p.chat.session.running)
        p.said += said
        if (said.queued) showSaid(p)
        try {
            c.sayToAgent(p.info.parent, p.info.job, text)
            // 闲着时说的：叫起来开一轮，同主会话发一句（你的话、运行状态行）；核心带上时推来的那一句不再画
            if (peek === p && !said.queued && !said.echoed) {
                said.drawn = true
                p.chat.transcript.userMessage(text, live = true)
                p.waking = true
                p.chat.session = p.chat.session.copy(running = true, turnStartedAt = wallClock(), retry = null)
                throttle.flushNow()
            }
        } catch (e: Exception) {
            log("agents/say ${p.info.job} failed: $e")
            p.said.remove(said)
            val stopped = (e as? RpcException)?.agentStopped == true
            if (peek === p) {
                if (stopped) p.refused = true
                p.info = p.info.copy(talkable = p.info.talkable && !stopped, queued = queuedOf(p))
                p.chat.session = p.chat.session.copy(agent = p.info)
                throttle.flushNow()
            }
            _takenBack.tryEmit(TakenBack(p.session, text, emptyList(), emptyList(), 0, filesTouched = false, jobs = 0))
            _jobNotes.tryEmit(JobNote.Failed(e.message ?: e.javaClass.simpleName))
        }
    }
    return true
}

/**
 * 打断正在看的子代理这一轮（子代理那一页的停止键、排着的话右边「立即发送」；同终端在子会话里按 `Esc`）：不停掉它，之后照样能说话；
 * 排着还没带上的话核心接着开一轮说它。这一轮收成「已中断」（[followPeek]）。要停掉它是右侧边栏任务卡片上的「停止」（`jobs/stop`）。
 */
fun Engine.interruptAgent() {
    scope.launch {
        val p = peek ?: return@launch
        val c = client ?: return@launch
        if (agentsVersion < AgentTalkApi.VERSION) return@launch
        p.interrupting = true
        val done = try {
            c.interruptAgent(p.info.parent, p.info.job)
        } catch (e: Exception) {
            log("agents/interrupt ${p.info.job} failed: $e")
            _jobNotes.tryEmit(JobNote.Failed(e.message ?: e.javaClass.simpleName))
            false
        }
        // 它已经闲着了（这一轮刚好完了）：什么都没做，下一次收尾照它自己的结局
        if (!done && peek === p) p.interrupting = false
    }
}

/**
 * 看着子代理时核心推来你说的一句（它下一次请求带上的那一刻，[SessionUpdate.UserMessageChunk]）：是这一阵往它说的（认法是同一段原话）交回
 * true，这一条不再照重放的办法画。闲着时说的已经画了；排着的这时从「排着的话」里拿掉、画进对话（落进它的这一轮，同终端，[Transcript.heard]）。
 */
internal fun Engine.heardByAgent(chat: Chat, u: SessionUpdate): Boolean {
    val p = peek?.takeIf { it.chat === chat } ?: return false
    if (Updates.isOutput(u)) p.heardPending = false
    if (u !is SessionUpdate.UserMessageChunk || replayedWokeOf(u.raw) != null || chat.session.replaying) return false
    val text = (u.content as? ContentBlock.Text)?.text ?: return false
    val hit = p.said.firstOrNull { it.text == text && !it.echoed } ?: return false
    hit.echoed = true
    p.said.remove(hit)
    if (!hit.queued) return hit.drawn
    // 排着的：这时才画进它的对话；同一次带上的几句（核心一句一条）并成一个气泡，不并进它前面主会话交代的那一句
    val inTurn = chat.session.running && chat.transcript.turnStartedAt != null
    p.heardKey = chat.transcript.heard(text, p.heardKey, wallClock(), inTurn)
    p.heardPending = inTurn
    showSaid(p)
    return true
}

/** 排着的话交给页面（它的那一页输入框上面那几行）。 */
private fun Engine.showSaid(p: Peek) {
    p.info = p.info.copy(queued = queuedOf(p))
    if (p.chat.session.agent != null) p.chat.session = p.chat.session.copy(agent = p.info)
    throttle.flushNow()
}

private fun queuedOf(p: Peek): List<Queued> = p.said.filter { it.queued }.map { Queued(it.id, it.text) }
