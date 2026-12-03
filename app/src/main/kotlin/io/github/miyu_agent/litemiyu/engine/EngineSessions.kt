package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.acp.AcpClient
import io.github.miyu_agent.litemiyu.acp.RpcException
import io.github.miyu_agent.litemiyu.acp.UnexpectedResponseException
import io.github.miyu_agent.litemiyu.acp.SessionInfo
import kotlinx.coroutines.launch

// Engine 里会话抽屉要的那几个方法：开新会话、切换、删除、重取列表；还有从设置页回来、首次引导的判断、过期的会话重接。
// 和 Engine.kt 是一个东西，只是分开放（Engine.kt 不超过 400 行）；线程的规矩同 Engine：活都交给 scope。
//
// 空的会话（一句话都没说过的）离开时删掉：核心对 session/new 开的会话都记在磁盘上、列进 session/list，不删的话每次启动、
// 每点一次「新会话」，抽屉里就多一个空的「新会话」。

/** 开一个新会话（[cwd] 不给用默认的工作目录）。有一轮在跑时不开；现在这个就是空的、目录也一样时不另开。 */
fun Engine.newSession(cwd: String? = null) {
    scope.launch {
        val c = client ?: return@launch
        if (session.running) return@launch
        val dir = cwd?.let(resolveDir) ?: workDir()
        if (session.status == SessionStatus.Open && transcript.isEmpty && session.cwd == dir) return@launch
        leave(c)
        openNew(c, dir)
    }
}

/**
 * 默认的工作目录变了（文件权限给了或者收回了）：当前会话还是空的（没说过话、没在跑）并且就在旧的默认目录 [from] 里，
 * 就换成新的默认目录里的新会话。人自己选过目录的、说过话的会话不动。
 */
fun Engine.defaultDirChanged(from: String) {
    scope.launch {
        val c = client ?: return@launch
        if (session.running || session.replaying || !transcript.isEmpty || session.cwd != from) return@launch
        val dir = workDir()
        if (dir == from) return@launch
        leave(c)
        openNew(c, dir)
    }
}

/** 切到会话 [info]（session/load，历史由核心重放）。有一轮在跑、正在载入、核心不在时不切，交回 false。 */
fun Engine.switchTo(info: SessionInfo): Boolean {
    val s = _open.value
    if (s.running || s.replaying || _core.value !is CoreStatus.Ready) return false
    if (info.sessionId == s.sessionId) return true
    scope.launch {
        val c = client ?: return@launch
        if (session.running || session.replaying) return@launch
        leave(c)
        load(c, info.sessionId, info.cwd.ifEmpty { workDir() })
    }
    return true
}

/** 删掉会话 [id]（磁盘上的）。删的是当前会话时先关掉它，再开一个新的。删完重取列表。 */
fun Engine.deleteSession(id: String) {
    scope.launch {
        val c = client ?: return@launch
        val current = id == session.sessionId
        if (current && session.running) return@launch
        if (current) close(c, id)
        queues.drop(id)
        try {
            c.deleteSession(id)
        } catch (e: Exception) {
            log("session/delete failed: $e")
        }
        if (current) openNew(c, session.cwd.ifEmpty { workDir() })
        refreshTitle(c)
    }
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
 * 从设置页、首次引导回到对话页时调：设置里写过配置，并且当前会话还是空的（没说过话）、或者开不成（没有模型），就新开一个
 * 会话换掉它，让新的配置生效（核心改了配置以后下一个新会话才认）。已经有内容的会话不动。
 */
fun Engine.backToChat() {
    scope.launch {
        if (!settings.consumeChanged()) return@launch
        val c = client ?: return@launch
        if (session.running || session.replaying) return@launch
        if (transcript.isEmpty || session.status !is SessionStatus.Open) {
            leave(c)
            openNew(c, session.cwd.ifEmpty { workDir() })
        }
    }
}

/**
 * 启动以后第一次开会话：列表里有还没有标题的会话（一句话都没说过；上次应用被系统结束、没来得及删的空会话），并且工作目录
 * 一样，就接着用最近的那一个，否则开一个新的。不这样的话，应用每被系统结束一次，抽屉里就多一个空的「新会话」。
 */
internal suspend fun Engine.openFirst(c: AcpClient, cwd: String) {
    val empty = try {
        c.listSessions().sessions.also { _sessions.value = it }.firstOrNull { it.title == null && it.cwd == cwd }
    } catch (e: Exception) {
        log("session/list failed: $e")
        null
    }
    if (empty != null) load(c, empty.sessionId, cwd) else openNew(c, cwd)
}

/** 离开当前会话：关掉它；一句话都没说过的顺便删掉（见文件开头）。 */
private suspend fun Engine.leave(c: AcpClient) {
    val id = session.sessionId ?: return
    close(c, id)
    if (transcript.isEmpty && !session.replaying) {
        try {
            c.deleteSession(id)
        } catch (e: Exception) {
            log("session/delete of the empty session failed: $e")
        }
    }
}

/** 关掉会话（停下在做的事）；关不成只记一笔。 */
private suspend fun Engine.close(c: AcpClient, id: String) {
    try {
        c.closeSession(id)
    } catch (e: Exception) {
        log("session/close failed: $e")
    }
}

/**
 * 过期的会话（[Engine.stale]）重接：先 session/close 再 session/resume（接上、不重放），核心照日志重开它、读新的配置。
 * 只在它空闲、发下一句话以前调（[Engine.send]）。成了交回 null（会话的配置项换成核心新给的）；不成交回核心给人看的话。
 */
internal suspend fun Engine.reattach(c: AcpClient, id: String): String? {
    try {
        c.closeSession(id)
    } catch (e: RpcException) {
        // 已经关了（上一次重接不成）也照样接着 resume。
        log("session/close before resume failed: ${e.code}")
    } catch (e: java.io.IOException) {
        return e.message ?: e.javaClass.simpleName
    }
    return try {
        val s = c.resumeSession(id, session.cwd.ifEmpty { workDir() })
        session = session.copy(options = s.configOptions, error = null)
        stale = false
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

/** 核心不发会话信息的更新：一轮结束后照 session/list 取标题（第一轮以后核心自己起的）。 */
internal suspend fun Engine.refreshTitle(c: AcpClient) {
    try {
        val list = c.listSessions()
        _sessions.value = list.sessions
        val title = list.sessions.firstOrNull { it.sessionId == session.sessionId }?.title
        if (title != null && title != session.title) {
            session = session.copy(title = title)
            publish()
        }
    } catch (e: Exception) {
        log("session/list failed: $e")
    }
}
