package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.acp.staleCursor
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

// 导出（[Export]）在 Engine 这一头的那一下：等这个会话载入完，再照它的记录写。抽屉里导出别的会话不切过去（miyu-web 不切）：
// 不在内存里的在后台照编号载入一份（[loadBehind]，历史由核心重放进它自己的那一份，正在看的会话不动）。
// 和 Engine.kt 是一个东西，只是分开放；在 Engine 的那一条线程上读会话的状态。

/** 写好的导出：[name] 是文件名（不带扩展名），[text] 是 Markdown。 */
data class Exported(val name: String, val text: String)

/**
 * 把会话 [sessionId] 写成 Markdown。还在载入（历史重放完以前）的等它载入完，最多等 [EXPORT_WAIT_MS]；不在内存里、载入不成的交回 null。
 * 还在跑的那一轮写到现在为止（回答接在最后）。
 */
suspend fun Engine.exportMarkdown(sessionId: String, options: Export.Options, words: Export.Words): Exported? = withContext(dispatcher) {
    if (!loadBehind(sessionId)) return@withContext null
    var waited = 0L
    while (true) {
        val chat = chatOf(sessionId) ?: return@withContext null
        val s = chat.session
        if (s.status is SessionStatus.LoadFailed || s.status is SessionStatus.Failed) return@withContext null
        if (!s.replaying && s.status == SessionStatus.Open) break
        if (waited >= EXPORT_WAIT_MS) return@withContext null
        delay(100)
        waited += 100
    }
    val chat = chatOf(sessionId) ?: return@withContext null
    // 分段载入的：手里最早那一段前面的照游标一段段取到头（不接进会话里那一份，看着的不变），拼在前面（docs/02 第三十一节）
    val earlier = earlierRows(chat) ?: return@withContext null
    val pending = if (chat.session.running) chat.transcript.pendingAnswer() else ""
    val title = chat.session.title ?: _sessions.value.firstOrNull { it.sessionId == sessionId }?.title
    Exported(Export.fileBase(title, sessionId), Export.markdown(title, sessionId, earlier + chat.transcript.snapshot(), options, words, pending))
}

/**
 * 分段载入的会话手里最早那一段前面的全部（照 `before` 一段段往前取到头，每段各自重放）；整份载入的、取到头了的是空的；取不成的是 null。
 * 中途游标失效（撤回、压缩过）的原地重新载入一次再从头取（[reloadPaged]）。
 */
private suspend fun Engine.earlierRows(chat: Chat): List<ChatItem>? {
    val c = client ?: return null
    val id = chat.id ?: return null
    var tries = 0
    while (true) {
        val p = chatOf(id)?.paging ?: return emptyList()
        val rows = ArrayList<ChatItem>()
        var before = p.before
        var more = p.more
        try {
            while (more && before != null) {
                val page = c.history.before(id, before, MAX_TURNS, EXPORT_BYTES)
                rows.addAll(0, replayPage(page.updates, replayMarks, wallClock))
                before = page.before
                more = page.more
            }
            return rows
        } catch (e: io.github.miyu_agent.litemiyu.acp.RpcException) {
            if (!e.staleCursor || tries++ > 0) return null.also { log("export: history failed: ${e.code}") }
            chatOf(id)?.let { reloadPaged(c, it, id) }
        } catch (e: Exception) {
            log("export: history failed: $e")
            return null
        }
    }
}

/**
 * 会话 [id] 不在内存里（或者那一份不全）：在后台照编号载入一份，不切过去、不交给页面。在内存里的、载入成了的交回 true。
 */
private suspend fun Engine.loadBehind(id: String): Boolean {
    chatOf(id)?.takeIf { !it.reload }?.let { return true }
    val c = client ?: return false
    val info = _sessions.value.firstOrNull { it.sessionId == id } ?: return false
    val chat = chatOf(id) ?: Chat(wallClock)
    chat.transcript.clear()
    chat.reload = false
    chat.stale = false
    val cwd = info.cwd.ifEmpty { workDir() }
    chat.session = OpenSession(status = SessionStatus.Opening, sessionId = id, title = info.title, cwd = cwd, replaying = true, commands = commandsSeen[id].orEmpty())
    chats[id] = chat
    val replay = replayFor()
    beforeLoad(chat, replay)
    return try {
        val s = c.loadSession(id, cwd, replay = replay)
        // 重放的通知都进了这一份再说「载入好了」（回答比通知先被处理到时导出会缺内容，同 [reloadInPlace]）
        c.caughtUp()
        if (replay != null) afterLoad(c, chat, s)
        chat.session = chat.session.copy(status = SessionStatus.Open, options = s.configOptions, preset = s.preset, replaying = false)
        markChanged()
        true
    } catch (e: Exception) {
        log("load $id for export failed: $e")
        chats.remove(id)
        false
    }
}

/** 导出时往前取一段最多多大（核心一次最多给 [MAX_TURNS] 轮）。 */
private const val EXPORT_BYTES = 4_194_304L

/** 等会话载入完最多等多久（毫秒）。 */
internal const val EXPORT_WAIT_MS = 30_000L
