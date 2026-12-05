package io.github.miyu_agent.litemiyu.platform

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import io.github.miyu_agent.litemiyu.MainActivity
import io.github.miyu_agent.litemiyu.R

/**
 * 通知的两个渠道和通知本身。渠道：「正在工作」（低重要性、不响）、「需要你回应、任务完成」（默认重要性）。
 * 点通知都回到应用（[MainActivity]，带上会话编号，回到那个会话）。
 */
object Notices {
    const val CH_WORKING = "working"
    const val CH_ATTENTION = "attention"
    const val ID_WORKING = 1

    /** 要人确认、提问（同一时刻只有一件，后来的换掉前面的）。 */
    const val ID_ASK = 2

    /** 一轮结束（成功或者出错）。 */
    const val ID_ENDED = 3

    fun idFor(kind: Attention.Kind): Int =
        if (kind == Attention.Kind.PERMISSION || kind == Attention.Kind.QUESTION) ID_ASK else ID_ENDED

    /** 会话编号放在点通知的 Intent 里。 */
    const val EXTRA_SESSION = "io.github.miyu_agent.litemiyu.SESSION"

    /** 建两个渠道（Android 8 起才有渠道；建过的再建只照现在的语言改名字，别的设置不变）。 */
    fun createChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        val working = NotificationChannel(CH_WORKING, context.getString(R.string.channel_working), NotificationManager.IMPORTANCE_LOW)
        working.setShowBadge(false)
        val attention = NotificationChannel(CH_ATTENTION, context.getString(R.string.channel_attention), NotificationManager.IMPORTANCE_DEFAULT)
        nm.createNotificationChannels(listOf(working, attention))
    }

    /**
     * 前台服务的通知：「LiteMiyu 正在工作」；一个会话在跑时写它的标题、带「停止」（停它）、点了回到它；几个在跑时写「N 个会话正在工作」、
     * 不带「停止」（不一下全停），点了进应用。
     */
    fun working(context: Context, note: WorkNote): Notification {
        val one = note.count <= 1
        val install = note.install
        val b = NotificationCompat.Builder(context, CH_WORKING).setSmallIcon(R.drawable.ic_notify)
        if (note.count == 0 && install != null) {
            // 只在装 Linux 环境：标题说装什么，正文说走到哪，点了进应用
            b.setContentTitle(context.getString(if (install.toolsOnly) R.string.linux_notif_tools else R.string.linux_notif_install))
                .setContentText(LinuxNotice.line(context, install))
                .setContentIntent(openApp(context, null))
        } else if (note.count == 0 && note.loops > 0) {
            // 只开着循环、挂着定时触发（docs/02 第二十三节）：写明开着循环、哪个会话，点了进那个会话（停在输入框上面那一格）
            val text = if (note.loops == 1) note.title ?: context.getString(R.string.untitled)
            else context.resources.getQuantityString(R.plurals.notif_looping_many, note.loops, note.loops)
            b.setContentTitle(context.getString(if (note.loops == 1 && note.loopOnce) R.string.notif_once else R.string.notif_looping))
                .setContentText(text)
                .setContentIntent(openApp(context, if (note.loops == 1) note.sessionId else null))
            if (install != null) b.setSubText(LinuxNotice.line(context, install))
        } else {
            val text = if (one) note.title ?: context.getString(R.string.untitled)
            else context.resources.getQuantityString(R.plurals.notif_working_many, note.count, note.count)
            b.setContentTitle(context.getString(R.string.notif_working))
                .setContentText(text)
                .setContentIntent(openApp(context, if (one) note.sessionId else null))
            // 会话在跑、同时在装：装的那一件写在通知头上的小字里
            if (install != null) b.setSubText(LinuxNotice.line(context, install))
        }
        if (install != null) {
            // 百分比不知道的（更新软件列表）不画进度条：不画系统那种一直在走的条
            if (install.percent != null) b.setProgress(100, install.percent, false)
            val cancel = PendingIntent.getService(
                context,
                REQ_CANCEL_INSTALL,
                Intent(context, WorkService::class.java).setAction(WorkService.ACTION_CANCEL_INSTALL),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            b.addAction(0, context.getString(R.string.linux_cancel_install), cancel)
        }
        // 只有后台任务在跑的（这一轮已经结束）不带「停止」：它只停这一轮；停后台任务要在应用里先问一句（docs/02 第十六节）
        if (one && note.count > 0 && note.sessionId != null && note.turn) {
            val stop = PendingIntent.getService(
                context,
                REQ_STOP,
                Intent(context, WorkService::class.java).setAction(WorkService.ACTION_STOP_TURN).putExtra(EXTRA_SESSION, note.sessionId),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            b.addAction(0, context.getString(R.string.stop), stop)
        }
        // 那一个会话开着循环（只开着循环的那条，和到点那一轮在跑时「正在工作」那条）：「停止循环」，同「停止」的做法（docs/02 第二十三节）。
        // 几个会话开着循环时不带（同「停止」：不一下全停，点了进应用）
        if (note.canStopLoop) {
            val stopLoop = PendingIntent.getService(
                context,
                REQ_STOP_LOOP,
                Intent(context, WorkService::class.java).setAction(WorkService.ACTION_STOP_LOOP).putExtra(EXTRA_SESSION, note.sessionId),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            b.addAction(0, context.getString(if (note.loopOnce) R.string.once_stop else R.string.loop_stop), stopLoop)
        }
        return b
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            // Android 12 起前台服务的通知默认晚 10 秒才显示；一轮可能就十来秒，马上显示。
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    /** 「需要你回应、任务完成」渠道的一条：标题说是什么事，正文是命令、问题、会话标题或者出错的原因。点了回到那个会话。 */
    fun attention(context: Context, e: Attention.Event, quiet: Boolean = false): Notification {
        val title = context.getString(
            when (e.kind) {
                Attention.Kind.PERMISSION -> R.string.notice_permission
                Attention.Kind.QUESTION -> R.string.notice_question
                Attention.Kind.DONE -> R.string.notice_done
                Attention.Kind.FAILED -> R.string.notice_failed
            },
        )
        val text = e.text ?: context.getString(if (e.kind == Attention.Kind.FAILED) R.string.notice_failed_text else R.string.untitled)
        return NotificationCompat.Builder(context, CH_ATTENTION)
            .setSmallIcon(R.drawable.ic_notify)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(openApp(context, e.sessionId))
            .setAutoCancel(true)
            // 只换标题的那一次（[AttentionNotifier]）不再响、不再弹
            .setOnlyAlertOnce(quiet)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setCategory(
                if (e.kind == Attention.Kind.DONE || e.kind == Attention.Kind.FAILED) NotificationCompat.CATEGORY_STATUS
                else NotificationCompat.CATEGORY_REMINDER,
            )
            .build()
    }

    /** 点了回到应用（[sessionId] 给了就回到那个会话）。 */
    fun openApp(context: Context, sessionId: String?): PendingIntent {
        val intent = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        if (sessionId != null) intent.putExtra(EXTRA_SESSION, sessionId)
        // 每个会话一个请求码，不然几条通知会共用同一个 PendingIntent（带的会话编号被后来的盖掉）。
        val code = REQ_OPEN + (sessionId?.hashCode() ?: 0)
        return PendingIntent.getActivity(context, code, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    private const val REQ_STOP = 1
    private const val REQ_OPEN = 2
    private const val REQ_CANCEL_INSTALL = 3
    private const val REQ_STOP_LOOP = 4
}
