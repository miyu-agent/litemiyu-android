package io.github.miyu_agent.litemiyu.engine

import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

// 导出（[Export]）在 Engine 这一头的那一下：等这个会话载入完（抽屉里导出别的会话时先切过去，历史由核心重放），再照它的记录写。
// 和 Engine.kt 是一个东西，只是分开放；在 Engine 的那一条线程上读会话的状态。

/** 写好的导出：[name] 是文件名（不带扩展名），[text] 是 Markdown。 */
data class Exported(val name: String, val text: String)

/**
 * 把会话 [sessionId] 写成 Markdown。还在载入（历史重放完以前）的等它载入完，最多等 [EXPORT_WAIT_MS]；不在内存里、载入不成的交回 null。
 * 还在跑的那一轮写到现在为止（回答接在最后）。
 */
suspend fun Engine.exportMarkdown(sessionId: String, options: Export.Options, words: Export.Words): Exported? = withContext(dispatcher) {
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
    val pending = if (chat.session.running) chat.transcript.pendingAnswer() else ""
    val title = chat.session.title ?: _sessions.value.firstOrNull { it.sessionId == sessionId }?.title
    Exported(Export.fileBase(title, sessionId), Export.markdown(title, sessionId, chat.transcript.snapshot(), options, words, pending))
}

/** 等会话载入完最多等多久（毫秒）。 */
internal const val EXPORT_WAIT_MS = 30_000L
