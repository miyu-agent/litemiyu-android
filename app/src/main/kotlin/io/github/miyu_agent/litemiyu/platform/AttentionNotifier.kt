package io.github.miyu_agent.litemiyu.platform

import android.content.Context
import androidx.core.app.NotificationManagerCompat
import io.github.miyu_agent.litemiyu.engine.Engine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * 应用不在前台时发「需要你回应、任务完成」的通知（判断在 [Attention]，哪个会话的都发，点了回到那个会话）。回到前台时把这些通知
 * 收掉（人已经看得到了；不在看的会话有事时应用里有横幅）。
 * [scope] 是主线程的。没有发通知的权限时什么都不发。
 */
class AttentionNotifier(context: Context, engine: Engine, visibility: Visibility, scope: CoroutineScope, private val log: (String) -> Unit) {
    private val app = context.applicationContext
    private val attention = Attention()

    init {
        // 所有会话的确认、提问（不只正在看的）
        scope.launch {
            combine(engine.allPending, visibility.foreground) { pending, fg -> pending to fg }
                .collect { (pending, fg) ->
                    for (e in attention.pending(pending, fg)) post(e)
                    if (fg) clear()
                }
        }
        // 每个会话的一轮结束
        scope.launch {
            engine.ended.collect { end -> attention.ended(end, visibility.foreground.value)?.let(::post) }
        }
        // 「任务完成」的正文是会话标题：新会话第一轮做完时核心还没起好标题，起好了（session/list 里有了）把那一条换成新标题，不再响一次
        scope.launch {
            engine.sessions.collect { list ->
                for (info in list) {
                    val e = titled[info.sessionId] ?: continue
                    val title = info.title ?: continue
                    // 人已经划掉了的不再发回来
                    if (title != e.text && showing(info.sessionId, e)) post(e.copy(text = title), quiet = true)
                }
            }
        }
    }

    private fun showing(tag: String, e: Attention.Event): Boolean = try {
        app.getSystemService(android.app.NotificationManager::class.java).activeNotifications
            .any { it.tag == tag && it.id == Notices.idFor(e.kind) }
    } catch (_: RuntimeException) {
        false
    }

    /** 发出去、还没收掉的「任务完成」（会话编号 → 那一条），标题跟着换用。只在主线程上改。 */
    private val titled = HashMap<String, Attention.Event>()

    private fun post(e: Attention.Event, quiet: Boolean = false) {
        val nm = NotificationManagerCompat.from(app)
        if (!nm.areNotificationsEnabled()) {
            log("notice not posted (notifications are off): ${e.kind}")
            return
        }
        try {
            // 一个会话一组（标签是会话编号）：别的会话的通知不换掉这一条；同一个会话后来的换掉前面的
            nm.notify(e.sessionId, Notices.idFor(e.kind), Notices.attention(app, e, quiet))
            posted += e.sessionId
            e.sessionId?.let { if (e.kind == Attention.Kind.DONE) titled[it] = e else titled.remove(it) }
            log("notice posted: ${e.kind}")
        } catch (_: SecurityException) {
            log("notice not posted (no permission): ${e.kind}")
        }
    }

    /** 发过通知的会话（标签），回到前台时收掉。只在主线程上改。 */
    private val posted = HashSet<String?>()

    private fun clear() {
        if (posted.isEmpty()) return
        val nm = NotificationManagerCompat.from(app)
        for (tag in posted) {
            nm.cancel(tag, Notices.ID_ASK)
            nm.cancel(tag, Notices.ID_ENDED)
        }
        posted.clear()
        titled.clear()
    }
}
