package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.acp.AcpClient
import io.github.miyu_agent.litemiyu.acp.RpcException
import io.github.miyu_agent.litemiyu.acp.UnexpectedResponseException
import io.github.miyu_agent.litemiyu.acp.SessionInfo
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// Engine 里会话抽屉要的那几个方法：开新会话、切换、重取列表（删除在 EngineRemove.kt）；还有从设置页回来、首次引导的判断、过期的会话重接。
// 和 Engine.kt 是一个东西，只是分开放（Engine.kt 不超过 400 行）；线程的规矩同 Engine：活都交给 scope。
//
// 几个会话同时运行（docs/02 第十节）：切会话、开新会话任何时候都行，切走的会话接着跑（不关它），切回来是它现在的样子；
// 已经在内存里的会话切回来不发 session/load，不在内存里的（刚启动、收掉了的、核心重新起过的）照编号载入。
//
// 空的会话（一句话都没说过的）离开时删掉：核心对 session/new 开的会话都记在磁盘上、列进 session/list，不删的话每次启动、
// 每点一次「新会话」，抽屉里就多一个空的「新会话」。

/** 开一个新会话（[cwd] 不给用默认的工作目录）。正在看的这个就是空的、目录也一样时不另开。别的会话在跑也照开。 */
fun Engine.newSession(cwd: String? = null) {
    scope.launch {
        val c = client ?: return@launch
        val dir = cwd?.let(resolveDir) ?: workDir()
        val s = view.session
        if (s.status == SessionStatus.Open && !s.running && s.untouched(view.transcript.isEmpty) && s.cwd == dir) return@launch
        leave(c, view)
        openNew(c, dir)
        trim()
    }
}

/**
 * `/new <预设名>`（核心带 `presets` 时，docs/01 第二十五节；照终端 `/new`）：在默认的工作目录里开一个用预设 [preset] 的新会话，不改默认预设。
 * 先问核心开不开得成：没有这个预设（`-32602`）的把核心的话交给 [onRefused]，不开、不离开正在看的会话（终端「没有预设「…」」弹一句、不开）；
 * 开成了的同 [newSession] 换过去。正在看的就是这个预设的空会话、目录也一样时不另开。
 */
fun Engine.newSessionWith(preset: String, onRefused: (String) -> Unit) {
    scope.launch {
        val c = client ?: return@launch
        val dir = workDir()
        val s = view.session
        if (s.status == SessionStatus.Open && !s.running && s.untouched(view.transcript.isEmpty) && s.cwd == dir && s.preset?.id == preset) return@launch
        val opened = try {
            c.newSession(dir, preset = preset)
        } catch (e: RpcException) {
            if (e.code == RpcException.INVALID_PARAMS) return@launch onRefused(e.message.orEmpty())
            null
        } catch (e: Exception) {
            null
        }
        leave(c, view)
        // 开不成的（别的原因）照 [openNew] 的办法再开一次，写出核心的话
        openNew(c, dir, preset, ready = opened)
        trim()
    }
}

/**
 * 默认的工作目录变了（文件权限给了或者收回了）：正在看的会话还是空的（没说过话、没在跑）并且就在旧的默认目录 [from] 里，
 * 就换成新的默认目录里的新会话。人自己选过目录的、说过话的会话不动。
 */
fun Engine.defaultDirChanged(from: String) {
    scope.launch {
        val c = client ?: return@launch
        val s = view.session
        if (s.running || s.replaying || !s.untouched(view.transcript.isEmpty) || s.cwd != from) return@launch
        val dir = workDir()
        if (dir == from) return@launch
        leave(c, view)
        openNew(c, dir)
    }
}

/** 切到会话 [info]。任何时候都能切（别的会话在跑也行）；核心不在时交回 false。 */
fun Engine.switchTo(info: SessionInfo): Boolean = switchTo(info.sessionId, info.cwd)

/** 照编号切（点了通知、横幅）：工作目录照内存里那一份、会话列表里的（[cwd] 给了用它）。 */
fun Engine.switchTo(sessionId: String, cwd: String = ""): Boolean {
    if (_core.value !is CoreStatus.Ready) return false
    scope.launch {
        val c = client ?: return@launch
        // 在看子代理时点了它的主会话（抽屉、横幅、通知）：回到主会话
        stopPeek(c)
        if (sessionId == view.id) return@launch
        val dir = cwd.ifEmpty { chats[sessionId]?.session?.cwd.orEmpty() }
            .ifEmpty { _sessions.value.firstOrNull { it.sessionId == sessionId }?.cwd.orEmpty() }
            .ifEmpty { workDir() }
        leave(c, view)
        val known = chats[sessionId]
        if (known != null && (!known.reload || known.session.running)) {
            // 在内存里：换指向就是了（核心自己开的一轮还没完的，先照收到的显示，完了再切过来时载入）。
            if (known.session.title == null || known.session.cwd.isEmpty()) {
                val info = _sessions.value.firstOrNull { it.sessionId == sessionId }
                known.session = known.session.copy(
                    title = known.session.title ?: info?.title,
                    cwd = known.session.cwd.ifEmpty { dir },
                )
            }
            view = known
            touch(known)
            seen(known)
            publishView()
        } else {
            load(c, known ?: chatFor(sessionId), sessionId, dir)
        }
        trim()
    }
    return true
}

/** 重取会话列表（打开抽屉时）。 */
fun Engine.refreshSessions() {
    scope.launch { client?.let { refreshTitle(it) } }
}

/**
 * 首次引导：核心带设置扩展、配置读得懂，并且没有一家能用的供应商（[SettingsState.hasUsableModel]，判断来自核心）、或者上次
 * 引导走到一半（[seen] 是走过的步骤，[finished] 是走完了，[OnboardingPlan.shouldOffer]）时，这个进程里第一次问交回 true，
 * 之后都是 false。页面在主线程上调。
 */
fun Engine.offerOnboarding(state: SettingsState, seen: Set<OnbStep> = emptySet(), finished: Boolean = false): Boolean {
    if (onboardingOffered || state.supported != true || state.providers == null) return false
    onboardingOffered = true
    return state.broken == null && OnboardingPlan.shouldOffer(state.hasUsableModel, seen, finished)
}

/**
 * 从设置页、首次引导回到对话页时调：设置里写过配置，并且正在看的会话还是空的（没说过话）、或者开不成（没有模型），就新开一个
 * 会话换掉它，让新的配置生效（核心改了配置以后下一个新会话才认）。已经有内容的会话等下一句话以前重接（[reattach]）；只有改了
 * 模型的资料（窗口、输入类型）时，闲着的当场重接：状态行、「这个会话」里的窗口和百分比马上是新的，不用等下一句话。在跑的照旧等
 * 这一轮完了、下一句话以前再重接。
 */
fun Engine.backToChat() {
    scope.launch {
        val facts = settings.consumeFactsChanged()
        if (!settings.consumeChanged()) return@launch
        val c = client ?: return@launch
        val chat = view
        val s = chat.session
        if (s.running || s.replaying || s.reverting) return@launch
        if (chat.transcript.isEmpty || s.status !is SessionStatus.Open) {
            leave(c, chat)
            openNew(c, s.cwd.ifEmpty { workDir() })
        } else if (facts && chat.stale && chat.jobs.running == 0) {
            val problem = reattach(c, chat)
            if (problem != null) log("reattach on return failed: $problem")
            if (chat === view) publish()
        }
    }
}

/**
 * 启动以后第一次开会话：回到上次正在看的那个会话 [last]（应用自己记着的编号；手机上进程在后台随时会被系统收掉，切回来应当还是刚才
 * 的对话）。它已经不在了（列表里没有、核心说没有这个会话）才照下面的：列表里有还没有标题的会话（一句话都没说过；上次应用被系统结束、
 * 没来得及删的空会话）并且工作目录一样，就接着用最近的那一个，否则开一个新的。上次看的就是一个空会话时载入的就是它，不另建。
 * 一时读不了的照 [loadFailed] 留在它上面、写原因、自动再试（同切会话），不悄悄换成新会话。
 */
internal suspend fun Engine.openFirst(c: AcpClient, cwd: String, last: String? = null) {
    val list = try {
        c.listSessions().sessions.also { _sessions.value = it }
    } catch (e: Exception) {
        log("session/list failed: $e")
        null
    }
    StartPick.back(list, last)?.let { back ->
        load(c, chatFor(back.sessionId), back.sessionId, back.cwd.ifEmpty { cwd })
        val failed = view.session.status as? SessionStatus.LoadFailed
        if (failed == null || !failed.missing) return
        // 核心说没有这个会话：照没记着的开
    }
    val empty = list?.let { StartPick.empty(it, cwd) }
    if (empty != null) load(c, chatFor(empty.sessionId), empty.sessionId, cwd)
    // 接着用的那个空会话载入不成：它是空的，不留在它上面，开一个新的
    if (empty == null || view.session.status is SessionStatus.LoadFailed) openNew(c, cwd)
}

/** 新开一个会话，开好了就是正在看的。[preset] 是指定的预设（`/new <预设名>`）；[ready] 是已经开好了的（[newSessionWith] 先问过核心）。 */
internal suspend fun Engine.openNew(c: AcpClient, cwd: String, preset: String? = null, ready: io.github.miyu_agent.litemiyu.acp.OpenedSession? = null) {
    val chat = Chat(wallClock)
    chat.session = OpenSession(status = SessionStatus.Opening, cwd = cwd)
    view = chat
    touch(chat)
    publishView()
    var opened = chat
    chat.session = try {
        val s = ready ?: c.newSession(cwd, preset = preset)
        // 核心回了新建以后才报命令；万一先到了（那时还不认这个会话编号），从 commandsSeen 补上；先到的别的东西已经收在 chats 里
        val early = chats[s.sessionId]
        val commands = early?.session?.commands?.takeIf { it.isNotEmpty() }
            ?: commandsSeen[s.sessionId].orEmpty()
        val next = chat.session.copy(status = SessionStatus.Open, sessionId = s.sessionId, options = s.configOptions, preset = s.preset, commands = commands)
        if (early != null) {
            early.reload = false
            opened = early
            if (view === chat) view = early
        }
        chats[s.sessionId] = opened
        next
    } catch (e: RpcException) {
        // 核心开不成会话时回 -32603：没有能用的模型（没配，或者配置读不了）；cwd 不对回 -32602。
        val status = if (e.code == RpcException.INTERNAL_ERROR) SessionStatus.NoModel(e.message.orEmpty())
        else SessionStatus.Failed(e.message.orEmpty())
        chat.session.copy(status = status)
    } catch (e: Exception) {
        chat.session.copy(status = SessionStatus.Failed(e.message ?: e.toString()))
    }
    opened.session = chat.session
    if (opened === view) publishView()
    markChanged()
}

/** 照编号载入会话（session/load，历史由核心重放），载入的就是正在看的。载入不成开一个新的。 */
internal suspend fun Engine.load(c: AcpClient, chat: Chat, id: String, cwd: String) {
    chat.stale = false
    chat.reload = false
    drop(chat)
    chat.transcript.clear()
    // 用量照这个会话重放来的（核心会再报）。命令先照这个会话上一次报的（[Engine.commandsSeen]），核心报了新的再换：原来已经开在核心
    // 那头的再载入一次核心不再报；核心 9ea3000 起（AD-73）回请求以后补报一次、和开会话时逐字一样，这一份只管补报到以前命令列表不空
    val title = _sessions.value.firstOrNull { it.sessionId == id }?.title ?: chat.session.title
    chat.session = OpenSession(status = SessionStatus.Opening, sessionId = id, title = title, cwd = cwd, replaying = true, commands = commandsSeen[id].orEmpty(), trims = chat.trims)
    chats[id] = chat
    view = chat
    touch(chat)
    seen(chat)
    publishView()
    // 核心能分段载入的只重放最近一段（EnginePages.kt）
    val replay = replayFor()
    beforeLoad(chat, replay)
    try {
        val s = c.loadSession(id, cwd, replay = replay)
        chat.session = chat.session.copy(status = SessionStatus.Open, options = s.configOptions, preset = s.preset)
        chat.loadTries = 0
        if (replay != null) {
            c.caughtUp()
            afterLoad(c, chat, s)
        }
    } catch (e: Exception) {
        log("load $id failed: $e")
        chat.holdReplay = false
        loadFailed(c, chat, id, cwd, e)
        return
    }
    if (chat === view) publish()
    markChanged()
    // 后台命令和子代理：载入、接上会话时核心不发通知，自己取一次（docs/01 第十一节）
    fetchJobs(chat)
    refreshTitle(c)
}

/**
 * 载入不成（照终端 `lm2-ui/src/app/unread.rs`）：留在这个会话上、写核心的话，不悄悄换成新会话。一时读不了的每 [LOAD_WAIT_MS] 自动再试，
 * 最多 [LOAD_TRIES] 次，还看着它才试；核心说没有这个会话的不自动试。人随时可以点「重试」（[retryLoad]）。核心不在了的另有核心的提示。
 */
private fun Engine.loadFailed(c: AcpClient, chat: Chat, id: String, cwd: String, e: Exception) {
    chat.transcript.clear()
    val missing = (e as? RpcException)?.code == RpcException.NOT_FOUND
    val again = !missing && !disconnected && chat.loadTries < LOAD_TRIES
    val detail = e.message ?: e.javaClass.simpleName
    chat.session = chat.session.copy(
        status = SessionStatus.LoadFailed(detail, if (again) wallClock() + LOAD_WAIT_MS else null, missing),
        replaying = false,
    )
    // 下次切过来、点「重试」时照编号再载入
    chat.reload = true
    if (chat === view) publish()
    if (!again) return
    chat.loadTries++
    scope.launch {
        delay(LOAD_WAIT_MS)
        if (chat === view && client === c && chat.session.status is SessionStatus.LoadFailed) load(c, chat, id, cwd)
    }
}

/** 载入不成的会话再试一次（「重试」）。 */
fun Engine.retryLoad() {
    scope.launch {
        val c = client ?: return@launch
        val chat = view
        val id = chat.id ?: return@launch
        if (chat.session.status !is SessionStatus.LoadFailed) return@launch
        chat.loadTries = 0
        load(c, chat, id, chat.session.cwd.ifEmpty { workDir() })
    }
}

/** 一时读不了以后隔多久自动再试、最多几次（终端 `unread.rs` 的 WAIT、TRIES）。 */
internal const val LOAD_WAIT_MS = 5_000L
internal const val LOAD_TRIES = 6

/** 正在看的会话换了：消息列表、后台任务、排队、提问、被冻住的提示都换成它的。 */
internal fun Engine.publishView() {
    throttle.flushNow()
    showJobs()
    showQueue()
    showPending()
    showFreeze()
}

/**
 * 离开会话 [chat]：一句话都没说过的（空闲、开着）关掉并删掉（见文件开头）；别的留着，接着跑、接着开着。说过话、后来撤光了的（[Chat.spoke]、
 * 有标题的）照终端留着：日志还在，能恢复，标题照旧（终端撤回不改标题）。
 */
private suspend fun Engine.leave(c: AcpClient, chat: Chat) {
    if (chat === view) stopPeek(c)
    val id = chat.id ?: return
    val s = chat.session
    if (!s.untouched(chat.transcript.isEmpty) || s.running || s.replaying || s.status != SessionStatus.Open || queues.of(id).items.isNotEmpty()) {
        // 留着的：往上翻了很多的分段载入的会话放掉手里的行，下次切回来从最近一段起（EnginePages.kt）
        trimAway(chat)
        return
    }
    try {
        c.closeSession(id)
    } catch (e: Exception) {
        log("session/close failed: $e")
    }
    try {
        c.deleteSession(id)
    } catch (e: Exception) {
        log("session/delete of the empty session failed: $e")
    }
    chats.remove(id)
    drop(chat)
}

/**
 * 过期的会话（[Chat.stale]）重接：先 session/close 再 session/resume（接上、不重放），核心照日志重开它、读新的配置。
 * 只在它空闲、发下一句话以前调（[Engine.startTurn]）；在跑的会话等这一轮完了、下一句话以前才轮到。
 * 成了交回 null（会话的配置项换成核心新给的）；不成交回核心给人看的话。
 */
internal suspend fun Engine.reattach(c: AcpClient, chat: Chat): String? {
    val id = chat.id ?: return null
    try {
        c.closeSession(id)
    } catch (e: RpcException) {
        // 已经关了（上一次重接不成）也照样接着 resume。
        log("session/close before resume failed: ${e.code}")
    } catch (e: java.io.IOException) {
        return e.message ?: e.javaClass.simpleName
    }
    return try {
        val s = c.resumeSession(id, chat.session.cwd.ifEmpty { workDir() })
        chat.session = chat.session.copy(options = s.configOptions, error = null)
        chat.stale = false
        null
    } catch (e: RpcException) {
        log("session/resume failed: ${e.code}")
        e.message.orEmpty().ifEmpty { "session/resume: ${e.code}" }
    } catch (e: java.io.IOException) {
        // 核心不在了：事件流里的 Disconnected 另外收尾。
        e.message ?: e.javaClass.simpleName
    } catch (e: UnexpectedResponseException) {
        e.message ?: e.javaClass.simpleName
    }
}

/** 核心不发会话信息的更新：一轮结束后照 session/list 取标题（第一轮以后核心自己起的），内存里每个会话的都换上。 */
internal suspend fun Engine.refreshTitle(c: AcpClient) {
    try {
        val list = c.listSessions()
        _sessions.value = list.sessions
        var changed = false
        for (info in list.sessions) {
            val chat = chatOf(info.sessionId) ?: continue
            val title = info.title ?: continue
            if (title == chat.session.title) continue
            chat.session = chat.session.copy(title = title)
            changed = true
            // 横幅说的是它：标题跟着换（一轮做完时核心还没起好标题）
            _otherNote.value?.let { n -> if (n.sessionId == info.sessionId) _otherNote.value = n.copy(title = title) }
            if (chat === view) publish()
        }
        if (changed) markChanged()
    } catch (e: Exception) {
        log("session/list failed: $e")
    }
}
