package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.acp.AcpClient
import io.github.miyu_agent.litemiyu.acp.RpcException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

// 删会话（抽屉里删一个、多选删几个）：照 miyu-web `ui/app.js` 的 removeMany，照先后一个一个删（核心没有一次删几个的方法），
// 删成的、没删成的分开记，删完交一次结果。和 Engine.kt 是一个东西，只是分开放。
//
// 一个一个删的那一步同原来删一个的路（帮手三十八）：在跑的先停下这一轮、等它收尾（最多 5 秒），关掉，再删；删的是正在看的
// 会话就再开一个新的。正在看的那个排在最后删：删到它以前对话页一直是它，不先换成新会话。
// 会话列表（session/list）只在整批删完以后取一次：原来删一个取一次，删五十个时抽屉跟着变五十次。

/**
 * 正在删的一批。[ids] 照删的先后（正在看的那个在最后）；[done] 删成的；[failed] 没删成的，值是核心的原话（核心不在了、删到一半
 * 断了的是 null，界面写「核心退出了」）。
 */
data class Removal(
    val ids: List<String> = emptyList(),
    val done: Set<String> = emptySet(),
    val failed: Map<String, String?> = emptyMap(),
) {
    /** 删完了几个（删成的、没删成的都算）。 */
    val handled: Int get() = done.size + failed.size

    /** 抽屉上先不画的：要删的里还没删不成的（删成的等新的列表到了自己没了）。 */
    val hidden: Set<String> get() = ids.toSet() - failed.keys

    /** 下一个要删的：正在看的 [current] 留到最后。 */
    fun next(current: String?): String? {
        val left = ids.filter { it !in done && it !in failed }
        return left.firstOrNull { it != current } ?: left.firstOrNull()
    }
}

/** 正在删的一批（没有在删的是 null）。 */
val Engine.removal: StateFlow<Removal?> get() = _removal.asStateFlow()

/** 一批删完了（删成几个、哪几个没删成和原因）：界面说一句。 */
val Engine.removed: SharedFlow<Removal> get() = removalDone.asSharedFlow()

/** 删掉会话 [id]（磁盘上的）。同 [deleteSessions]。 */
fun Engine.deleteSession(id: String) = deleteSessions(listOf(id))

/**
 * 删掉 [ids] 这几个会话。在跑的先停下（界面先问过一句）。正在删的时候又来的接在后面删，同一批交结果。
 * 删完重取一次列表。
 */
fun Engine.deleteSessions(ids: Collection<String>) {
    scope.launch {
        val now = _removal.value
        val add = ids.distinct().filter { now == null || it !in now.ids }
        if (add.isEmpty()) return@launch
        _removal.value = (now ?: Removal()).let { it.copy(ids = it.ids + add) }
        // 已经在删的：接在后面，由那一趟删
        if (now != null) return@launch
        while (true) {
            val r = _removal.value ?: break
            val id = r.next(view.id) ?: break
            val why = removeOne(id)
            // 删的这一会儿可能又接进来几个：照现在的那一份记
            _removal.update { now -> now?.let { if (why == null) it.copy(done = it.done + id) else it.copy(failed = it.failed + (id to why.message)) } }
        }
        val c = client?.takeIf { !disconnected }
        if (c != null) refreshTitle(c)
        val r = _removal.value ?: return@launch
        _removal.value = null
        removalDone.tryEmit(r)
    }
}

/** 没删成：[message] 是核心的原话，核心不在了是 null。 */
private class Refused(val message: String?)

/**
 * 删一个（磁盘上的）。交回没删成的原因（删成了是 null）；删的是正在看的那个时开一个新的。
 * 关不掉（session/close 出错）照删；核心说删不了的，应用这边的那一份照样收掉，列表重取以后它还在。
 */
private suspend fun Engine.removeOne(id: String): Refused? {
    val c = client?.takeIf { !disconnected } ?: return Refused(null)
    val chat = chatOf(id)
    if (chat != null && chat.session.running) {
        cancelTurn(id)
        // 等核心回 cancelled（一般很快）；最多 5 秒，过了照样删
        var waited = 0
        while (chat.session.running && waited < 50) {
            delay(100)
            waited++
        }
    }
    try {
        c.closeSession(id)
    } catch (e: Exception) {
        log("session/close failed: $e")
    }
    queues.drop(id)
    commandsSeen.remove(id)
    unseen.remove(id)
    freezeNotes.remove(id)
    if (_otherNote.value?.sessionId == id) _otherNote.value = null
    if (chat != null) {
        chats.remove(id)
        drop(chat)
        if (chat.session.running) chat.session = chat.session.copy(running = false)
    }
    if (none { it.session.running }) stopHeartbeat()
    val why = deleteOnCore(c, id)
    if (chat != null && chat === view && !disconnected) openNew(c, chat.session.cwd.ifEmpty { workDir() })
    markChanged()
    return why
}

/** session/delete：核心回错的交回它的原话；连接断了（核心退出了）交回原因是 null 的。 */
private suspend fun Engine.deleteOnCore(c: AcpClient, id: String): Refused? = try {
    c.deleteSession(id)
    null
} catch (e: RpcException) {
    log("session/delete failed: $e")
    Refused(e.message.orEmpty().ifEmpty { "session/delete: ${e.code}" })
} catch (e: java.io.IOException) {
    log("session/delete failed: $e")
    Refused(null)
} catch (e: kotlinx.coroutines.CancellationException) {
    throw e
} catch (e: Exception) {
    log("session/delete failed: $e")
    Refused(if (disconnected) null else e.message ?: e.javaClass.simpleName)
}
