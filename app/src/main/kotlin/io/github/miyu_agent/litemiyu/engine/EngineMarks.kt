package io.github.miyu_agent.litemiyu.engine

import kotlinx.coroutines.launch

// Engine 里几个会话同时运行要的那几样（docs/02 第十节）：会话列表上的标记（照 miyu-web 侧边栏：在跑、在等你、做完了没看）、
// 不在看的会话有事时的横幅、正在看的会话的提问、内存里留几份。和 Engine.kt 是一个东西，只是分开放；线程的规矩同 Engine。

/** 会话 [sid] 的那一份；内存里没有就建一份空的（还没载入）。 */
internal fun Engine.chatFor(sid: String): Chat = chatOf(sid) ?: Chat(wallClock).also {
    it.session = OpenSession(sessionId = sid)
    chats[sid] = it
}

/** 这一份刚被看、被用。 */
internal fun Engine.touch(chat: Chat) {
    chat.used = ++uses
}

/** 有新内容（任何一个会话）：最多一秒换一次 [Engine.beat]（唤醒锁看它；一秒一次，主线程上的收集不跟着字的快慢走）。 */
internal fun Engine.beatNow() {
    val now = monoClock()
    if (now - _beat.value >= 1_000) _beat.value = now
}

/**
 * 一轮结束：交一条 [TurnEnd]（系统通知）；不在看的会话做完、出错了记「没看」，在应用里给一条横幅。人自己停下的不算。
 */
internal fun Engine.turnEnded(chat: Chat, outcome: TurnOutcome) {
    val id = chat.id ?: return
    _ended.tryEmit(TurnEnd(id, outcome, chat.session.title))
    val kind = when (outcome) {
        TurnOutcome.Done -> Unseen.DONE
        TurnOutcome.Cancelled -> null
        else -> Unseen.FAILED
    }
    if (kind != null && chat !== view) {
        unseen[id] = kind
        _otherNote.value = OtherNote(id, if (kind == Unseen.DONE) OtherNote.Kind.DONE else OtherNote.Kind.FAILED, chat.session.title)
    }
    markChanged()
}

/** 提问来了、答了：正在看的会话的交给页面；不在看的会话在等你了给一条横幅；标记跟着换。 */
internal fun Engine.pendingChanged() {
    showPending()
    val waiting = replies.pending.value.mapNotNull { it.sessionId }.toSet()
    for (sid in waiting) {
        if (sid == view.id || markOf(sid).waiting) continue
        _otherNote.value = OtherNote(sid, OtherNote.Kind.WAITING, chatOf(sid)?.session?.title)
    }
    // 横幅说的那个会话不等了（答了、收回了）：横幅收掉
    _otherNote.value?.let { n -> if (n.kind == OtherNote.Kind.WAITING && n.sessionId !in waiting) _otherNote.value = null }
    markChanged()
}

/** 正在看的会话的提问交给页面。 */
internal fun Engine.showPending() {
    val id = view.id
    val mine = replies.pending.value.filter { it.sessionId == id }
    if (mine != _pending.value) _pending.value = mine
}

/** 提问的请求里没有会话编号：有一个会话在跑就归它，不然归正在看的。 */
internal fun Engine.askOwner(): String? = all().filter { it.session.running }.singleOrNull()?.id ?: view.id

private fun Engine.markOf(sid: String): SessionActivity = _activity.value[sid] ?: SessionActivity()

/** 重算会话列表上的标记；没变就不交（抽屉不重组）。 */
internal fun Engine.markChanged() {
    val out = LinkedHashMap<String, SessionActivity>()
    for (chat in all()) {
        val id = chat.id ?: continue
        val loop = chat.session.loop
        val a = SessionActivity(chat.session.running, replies.waiting(id), unseen[id], chat.session.title, chat.jobs.running, loop != null, loop?.next, loop?.once == true)
        if (!a.quiet) out[id] = a
    }
    for ((id, u) in unseen) if (id !in out) out[id] = SessionActivity(unseen = u)
    if (out != _activity.value) _activity.value = out
}

/** 看了会话 [chat]：「没看」的标记、说它的横幅都清掉。 */
internal fun Engine.seen(chat: Chat) {
    val id = chat.id ?: return
    if (unseen.remove(id) != null) markChanged()
    if (_otherNote.value?.sessionId == id) _otherNote.value = null
}

/** 横幅看过了（点了叉）。 */
fun Engine.dismissOtherNote() {
    scope.launch { _otherNote.value = null }
}

/**
 * 内存里的会话多过 [Engine.KEEP] 份：最久没用的、闲着的（不是正在看的、没在跑、没在载入、不在等人回答）收掉，
 * 并在核心那头关掉它（session/close，和核心同时醒着的个数对齐）。收掉的会话再切过去时照常 session/load。
 */
internal suspend fun Engine.trim() {
    while (chats.size > Engine.KEEP) {
        val victim = chats.values
            // 有后台任务在跑的也不收：session/close 会停下它们（核心那头同样不让这种会话歇下）；开着循环、挂着定时触发的同样（关了循环跟着停，
            // docs/01 第二十节第七小节；核心那头开着循环的会话不歇）
            .filter { it !== view && !it.session.running && it.jobs.running == 0 && it.session.loop == null && !it.session.replaying && !replies.waiting(it.id) }
            .minByOrNull { it.used } ?: return
        val id = victim.id ?: return
        chats.remove(id)
        drop(victim)
        client?.let { c -> runCatching { c.closeSession(id) }.onFailure { log("session/close (trim) failed: $it") } }
    }
}

/** 一份不要了：显示着的图交给 discard 删掉。 */
internal fun Engine.drop(chat: Chat) {
    if (chat.shownPictures.isNotEmpty()) {
        discard(ArrayList(chat.shownPictures))
        chat.shownPictures.clear()
    }
}
