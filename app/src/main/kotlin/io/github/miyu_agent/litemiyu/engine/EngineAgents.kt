package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.acp.JobKind
import io.github.miyu_agent.litemiyu.acp.JobState
import io.github.miyu_agent.litemiyu.acp.RpcException
import io.github.miyu_agent.litemiyu.acp.unviewAgent
import io.github.miyu_agent.litemiyu.acp.viewAgent
import kotlinx.coroutines.launch

// Engine 里切进去看子代理的对话（docs/01 第十五节第二条；界面 docs/02 第二十一节）。照终端：状态行上选一个子代理，正文换成它的对话、
// 跟着它长，选「主会话」回来（`lm2-ui` 的 `app/agents.rs`、`ui/agents.rs`）。核心 `agents` ≥ 2 起能往里说话、打断它这一轮
// （EngineAgentTalk.kt），旧的核心只读。
//
// 子代理的对话是另一份 [Chat]（[Peek.chat]），核心推来的东西带子会话自己的编号，照编号放进这一份（[target]），和主会话、别的会话、
// 别的子代理各是各的：页面换成这一份（[shown]），主会话那一份（[Engine.view]）接着收它自己的，排着的话、草稿、滚到哪都不动。
// 和 Engine.kt 是一个东西，只是分开放；线程的规矩同 Engine。

/**
 * 正在看的子代理：[info] 给页面，[chat] 是它的对话，[session] 是子会话的编号。往里说的话（[said]）、是不是刚打断过（[interrupting]）、
 * 刚叫醒还没等到列表说它在跑（[waking]）只在看着它的这一阵记着（EngineAgentTalk.kt）。
 */
internal class Peek(var info: AgentPeek, val chat: Chat, val session: String) {
    val said = ArrayList<SaidToAgent>()
    var interrupting = false
    var waking = false

    /** 核心回过「它已经停了」：列表下一条通知以前也当它不能说话。 */
    var refused = false

    /** 刚画进对话的那一句被带上的话（同一次带上的下一句并进它，[Transcript.heard]）；[heardPending]：它在这一轮里、后面还没有输出。 */
    var heardKey: String? = null
    var heardPending = false
}

/** 页面上正在画的那一份：在看子代理时是它的对话，不然是正在看的会话。 */
internal fun Engine.shown(): Chat = peek?.chat ?: view

/**
 * 核心推来的一条（会话编号 [sid]）该并进哪一份：正在看的子代理的、内存里的会话的，没在内存里的先收下（[adopt]）。不看了的子代理还晚到
 * 的几条（unview 以前已经在路上的）丢掉，不当成一个会话收下。
 */
internal fun Engine.target(sid: String): Chat? {
    peek?.takeIf { it.session == sid }?.let { return it.chat }
    chatOf(sid)?.let { return it }
    if (all().any { c -> c.jobs.jobs.any { it.kind == JobKind.AGENT && it.session == sid } }) return null
    return adopt(sid)
}

/** 能不能切进去看 [job]：子代理、核心已经给了它的子会话编号、核心带 agents。 */
fun Engine.canViewAgent(job: io.github.miyu_agent.litemiyu.acp.Job): Boolean = agentsOn && job.kind == JobKind.AGENT && job.session != null

/**
 * 切进去看正在看的会话里的子代理 [job]（点状态行上那一行、右侧边栏「后台任务」卡里那一行）。先换成它的对话（正在载入），核心把到现在为止的发完、
 * 回答以后照它画；读不了的写核心的原话，留在那一页上，能回主会话。再点同一个不重来。
 */
fun Engine.viewAgent(job: String) {
    scope.launch {
        val c = client ?: return@launch
        val parent = view
        val pid = parent.id ?: return@launch
        val item = parent.jobs.jobs.firstOrNull { it.job == job && it.kind == JobKind.AGENT } ?: return@launch
        val sid = item.session ?: return@launch
        if (peek?.let { it.info.parent == pid && it.info.job == job } == true) return@launch
        stopPeek(c)
        val chat = Chat(wallClock)
        val info = AgentPeek(pid, job, item.title, "", item.fork, talkable = talkable(item))
        chat.session = OpenSession(
            status = SessionStatus.Opening, sessionId = sid, title = item.title, cwd = parent.session.cwd,
            replaying = true, spoke = true, agent = info,
        )
        val p = Peek(info, chat, sid)
        peek = p
        publish()
        try {
            val r = c.viewAgent(pid, job)
            // 核心先把到现在为止的重放完再回答：回答不走事件流、比重放的通知先到这里，等它们都进了这一份再说「载入好了」（不然页面先画出
            // 不在载入、只有一半的对话，下一刻才补全；EngineAgentsTest 时好时坏就是这个，帮手七十七查到的）
            c.caughtUp()
            if (peek !== p) return@launch
            val tag = r.tag.ifEmpty { item.title }
            chat.transcript.liveTurns = true
            val now = parent.jobs.jobs.firstOrNull { it.job == job }
            val running = r.running && now?.let { it.running && it.working } != false
            if (running) chat.transcript.resumeRunning(wallClock())
            // 运行状态行的用时：切进去那一刻在跑的这一轮照它派出去的时刻算（同状态行那一行右边的用时；第一轮就是派出去那一刻开始的），
            // 之后的轮照它开始的时刻（[followPeek]）
            p.info = p.info.copy(tag = tag)
            chat.session = chat.session.copy(
                status = SessionStatus.Open, replaying = false, running = running,
                turnStartedAt = if (running) now?.startedAt ?: wallClock() else null, agent = p.info,
            )
        } catch (e: Exception) {
            if (peek !== p) return@launch
            log("agents/view $job failed: $e")
            val gone = (e as? RpcException)?.dataString("reason") == "session_gone"
            chat.session = chat.session.copy(status = SessionStatus.LoadFailed(e.message ?: e.javaClass.simpleName, null, gone), replaying = false)
        }
        throttle.flushNow()
    }
}

/** 回到主会话（点「主会话」那一行、顶栏的返回、系统的返回键）：告诉核心不看了，页面换回主会话现在的样子。 */
fun Engine.backToMain() {
    scope.launch { client?.let { stopPeek(it) } ?: dropPeek() }
}

/** 不看了：页面换回正在看的会话，告诉核心停推（核心当场回；先说完不看了，再做接下来的事：要别的子代理、切会话）。没在看子代理的什么都不做。 */
internal suspend fun Engine.stopPeek(c: io.github.miyu_agent.litemiyu.acp.AcpClient) {
    val p = peek ?: return
    dropPeek()
    runCatching { c.unviewAgent(p.info.parent, p.info.job) }.onFailure { log("agents/unview ${p.info.job} failed: $it") }
}

/** 页面换回正在看的会话（核心退出了、切了会话时也走这里）。 */
internal fun Engine.dropPeek() {
    if (peek == null) return
    peek = null
    publishView()
}

/** 应用到后台：不看了（核心停推），记着看的是哪个；回到前台照它再看一次（[resumePeek]）。 */
fun Engine.pausePeek() {
    scope.launch {
        val p = peek ?: return@launch
        val c = client ?: return@launch
        pausedPeek = p.info.parent to p.info.job
        runCatching { c.unviewAgent(p.info.parent, p.info.job) }.onFailure { log("agents/unview ${p.info.job} failed: $it") }
    }
}

/** 回到前台：后台时在看的子代理还是在看着的，重新要一遍它的对话（在后台时核心没推的接上）。 */
fun Engine.resumePeek() {
    scope.launch {
        val (pid, job) = pausedPeek ?: return@launch
        pausedPeek = null
        val p = peek ?: return@launch
        if (p.info.parent != pid || p.info.job != job || view.id != pid) return@launch
        peek = null
        viewAgent(job)
    }
}

/**
 * 主会话的列表变了（[setJobs]）：正在看的子代理这一轮开始、结束跟着列表（`activity.working`，核心子代理的一轮不发 `woke`）：开始了照现场
 * 开轮（时间线展开、运行状态行），结束了收尾（做完的「完成」，被停的「已中断」）。
 */
internal fun Engine.followPeek(parent: Chat) {
    val p = peek ?: return
    if (p.info.parent != parent.id) return
    val item = parent.jobs.jobs.firstOrNull { it.job == p.info.job } ?: return
    val working = item.running && item.working
    val chat = p.chat
    // 能不能说话跟着列表（停了、叫不起来以后是假）：输入框和只读的那一条换过来
    val talk = talkable(item) && !p.refused
    if (talk != p.info.talkable) {
        p.info = p.info.copy(talkable = talk)
        if (chat.session.agent != null) chat.session = chat.session.copy(agent = p.info)
        throttle.flushNow()
    }
    if (working) p.waking = false
    // 刚往闲着的它说了一句（这一轮已经画上了）、列表还没说它在跑：先不收尾
    if (!working && p.waking && item.state != JobState.STOPPED) return
    if (chat.session.status != SessionStatus.Open || working == chat.session.running) return
    if (working) {
        chat.session = chat.session.copy(running = true, turnStartedAt = wallClock())
    } else {
        // 停掉的、被打断的（子代理页的停止键、「立即发送」）收成「已中断」，做完的「完成」
        val cut = item.state == JobState.STOPPED || p.interrupting
        p.interrupting = false
        p.waking = false
        // 你说的那一句刚接在这一轮后面、它还没说什么这一轮就完了（这一轮最后一次请求已经在路上，核心完了另开一轮答它）：那一句是下一轮的开头，
        // 挪到这一轮的收尾行后面
        val next = if (p.heardPending) chat.transcript.takeLastSaid(p.heardKey) else null
        p.heardPending = false
        chat.transcript.finishTurn(if (cut) TurnOutcome.Cancelled else TurnOutcome.Done, null)
        chat.session = chat.session.copy(running = false, turnStartedAt = null, retry = null)
        if (next != null) p.heardKey = chat.transcript.heard(next, null, wallClock(), inTurn = false)
    }
    throttle.flushNow()
}
