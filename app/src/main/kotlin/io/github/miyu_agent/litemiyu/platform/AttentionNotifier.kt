package io.github.miyu_agent.litemiyu.platform

import android.content.Context
import androidx.core.app.NotificationManagerCompat
import io.github.miyu_agent.litemiyu.engine.Engine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * 应用不在前台时发「需要你回应、任务完成」的通知（判断在 [Attention]）。回到前台时把这些通知收掉（人已经看得到了）。
 * [scope] 是主线程的。没有发通知的权限时什么都不发。
 */
class AttentionNotifier(context: Context, engine: Engine, visibility: Visibility, scope: CoroutineScope, private val log: (String) -> Unit) {
    private val app = context.applicationContext
    private val attention = Attention()

    init {
        scope.launch {
            combine(engine.open, engine.pending, visibility.foreground) { open, pending, fg -> Triple(open, pending, fg) }
                .collect { (open, pending, fg) ->
                    for (e in attention.feed(open, pending, fg)) post(e)
                    if (fg) clear()
                }
        }
    }

    private fun post(e: Attention.Event) {
        val nm = NotificationManagerCompat.from(app)
        if (!nm.areNotificationsEnabled()) {
            log("notice not posted (notifications are off): ${e.kind}")
            return
        }
        try {
            nm.notify(Notices.idFor(e.kind), Notices.attention(app, e))
            log("notice posted: ${e.kind}")
        } catch (_: SecurityException) {
            log("notice not posted (no permission): ${e.kind}")
        }
    }

    private fun clear() {
        val nm = NotificationManagerCompat.from(app)
        nm.cancel(Notices.ID_ASK)
        nm.cancel(Notices.ID_ENDED)
    }
}
