package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.acp.AcpClient
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

// Engine 起核心、握手、核心退出（原来在 Engine.kt 里，Engine.kt 不超过 400 行，搬到这里，行为不变），和不出声地重起（[relaunchQuietly]）。
// 和 Engine.kt 是一个东西，只是分开放；线程的规矩同 Engine。

/**
 * 起核心、握手，再开会话：[resume] 是核心退出以后照编号接着用的会话（[Engine.restart]），不然回到 [last]（[openFirst]）。
 * [quiet] 为真是不出声地重起（[relaunchQuietly]）：先等旧的退出，页面上照旧是「已连接」（不出「正在启动」），握完手以后照 [relaunched] 接回来。
 */
internal suspend fun Engine.connect(resume: String?, last: String? = null, quiet: Boolean = false) {
    generation++
    val gen = generation
    val old = gone
    client?.close()
    client = null
    exit = null
    disconnected = false
    replies.clear()
    // 旧的还开着会话的文件：等它退出再起新的（读到文件尾、被结束，一般几十毫秒；等不到也接着起）
    if (quiet) withTimeoutOrNull(OLD_EXIT_MS) { old?.await() } else _core.value = CoreStatus.Starting
    val done = CompletableDeferred<Unit>()
    gone = done
    val transport = try {
        launcher.launch { code, tail ->
            done.complete(Unit)
            scope.launch { if (gen == generation) onExit(code, tail) }
        }
    } catch (e: Exception) {
        _core.value = CoreStatus.Failed(e.message ?: e.toString())
        return
    }
    val c = AcpClient(transport, log)
    client = c
    scope.launch { c.events.collect { if (gen == generation) handle(it) } }
    val init = try {
        c.initialize(clientInfo)
    } catch (e: Exception) {
        if (!disconnected) _core.value = CoreStatus.Failed(e.message ?: e.toString())
        return
    }
    val settingsVersion = init.agentCapabilities.settingsVersion
    val caps = init.agentCapabilities
    jobsOn = caps.jobsVersion != null
    agentsOn = caps.agentsVersion != null
    agentsVersion = caps.agentsVersion ?: 0
    peersOn = caps.peersVersion != null
    loopVersion = caps.loopVersion ?: 0
    replayMarks = caps.replayMarksVersion != null
    paged = caps.historyVersion != null
    presets.version = caps.presetsVersion ?: 0
    _core.value = CoreStatus.Ready(
        init.agentInfo?.name, init.agentInfo?.version, settingsVersion, caps.undoVersion != null, caps.renameVersion != null, caps.restoreVersion != null,
        jobsOn, caps.linuxVersion != null, caps.skillsVersion != null, presets = caps.presetsVersion ?: 0, mcp = caps.mcpVersion != null, ignored = caps.ignoredVersion != null,
        languages = caps.languages, picture = caps.picture, history = paged, tools = caps.toolsVersion != null,
    )
    settings.connected(settingsVersion, caps.modelsVersion, caps.clearedVersion)
    _connections.value++
    val cwd = view.session.cwd.ifEmpty { workDir() }
    when {
        quiet -> relaunched(c, resume, cwd)
        resume != null -> load(c, chatFor(resume), resume, cwd)
        else -> openFirst(c, cwd, last)
    }
}

internal fun Engine.onDisconnected() {
    disconnected = true
    peek = null
    settings.disconnected()
    replies.clear()
    for (chat in all()) {
        if (chat.session.running) {
            chat.transcript.abandonRunning()
            chat.transcript.finishTurn(TurnOutcome.CoreExited, chat.turnModel)
        }
        chat.session = chat.session.copy(running = false, replaying = false, compacting = null, retry = null, reverting = false, loop = null, notices = emptyList())
        chat.wokeTurn = null
        jobsGone(chat)
        chat.id?.let { queues.hold(it, Hold.CORE_EXITED) }
        // 新起的核心里这些会话都还没打开：用到时照编号载入。
        chat.reload = true
    }
    stopHeartbeat()
    showQueue()
    markChanged()
    val e = exit
    _core.value = CoreStatus.Exited(e?.first, e?.second.orEmpty())
    throttle.flushNow()
}

internal fun Engine.onExit(code: Int, tail: List<String>) {
    exit = code to tail
    if (_core.value is CoreStatus.Exited || disconnected) _core.value = CoreStatus.Exited(code, tail)
}

/**
 * 核心里什么都没在跑（docs/02 第二十六节第 2 条）：没有会话在跑一轮、在载入、在撤回或者恢复、在起名，没有在等人回答的提问，
 * 没有开着的循环和定时触发，没有在跑的后台命令和子代理，没有排着没发的话，没有在换的模型，没有在看子代理的对话。
 * 这时重起核心不打断谁（[relaunchQuietly]）。在 Engine 的线程上读。
 */
internal fun Engine.quietNow(): Boolean =
    peek == null && pausedPeek == null && optionCalls == 0 && replies.pending.value.isEmpty() && !disconnected && client != null &&
        _core.value is CoreStatus.Ready && all().none { chat ->
            val s = chat.session
            s.running || s.replaying || s.reverting || s.compacting != null || s.loop != null || chat.jobs.running > 0 ||
                chat.pendingRename != null || chat.id?.let { !queues.of(it).isEmpty } == true
        }

/**
 * 核心闲着（[quietNow]）就不出声地重起它，交回重起了没有（应用的语言变了：核心只在起来时定说哪种语言，docs/02 第二十六节）。
 * 不闲的什么都不做，交回假（等下一次有东西变了再问）。重起：先关掉旧的、等它退出，再起新的；页面上一直是旧的内容，不出「正在启动」
 * 「正在载入」，不弹提示（[relaunched]）。
 */
suspend fun Engine.relaunchQuietly(): Boolean = kotlinx.coroutines.withContext(dispatcher) {
    if (!quietNow()) return@withContext false
    log("relaunch core quietly")
    val chat = view
    // 重起的这一阵在这个会话里发的话排着（同撤回、恢复时），接回来以后接着发
    if (chat.session.status == SessionStatus.Open) chat.session = chat.session.copy(reverting = true)
    scope.launch { connect(resume = chat.id, quiet = true) }
    true
}

/**
 * 不出声地重起好了（握完手）：内存里别的会话都是旧核心的，用到时照编号重新载入（同核心退出以后）；正在看的 [id] 照编号原地重放
 * （[reloadInPlace]：旧的内容一直留在屏幕上，列表的位置、正在编辑的那一句、输入框里的字和图都不动），接着取它的后台任务、发排着的话。
 * 正在看的不是一个开着的会话（还没开成、开不成）的照启动时的办法开（[openFirst]）。
 */
private suspend fun Engine.relaunched(c: AcpClient, id: String?, cwd: String) {
    for (chat in all()) {
        if (chat === view) continue
        chat.reload = true
        jobsGone(chat)
    }
    val chat = view
    if (id == null || chat.id != id || !chat.session.reverting) {
        chat.session = chat.session.copy(reverting = false)
        openFirst(c, cwd, id)
        return
    }
    chat.session = chat.session.copy(reverting = false)
    val now = reloadInPlace(c, chat, id, keep = true)
    fetchJobs(now)
    if (now === view) publish()
    log("relaunched quietly: back in place")
    drain(now)
}

/** 不出声地重起时最多等旧的核心退出多久。 */
private const val OLD_EXIT_MS = 2_000L
