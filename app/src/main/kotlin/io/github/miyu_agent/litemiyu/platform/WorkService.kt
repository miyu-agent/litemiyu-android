package io.github.miyu_agent.litemiyu.platform

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import io.github.miyu_agent.litemiyu.LiteMiyuApp
import io.github.miyu_agent.litemiyu.engine.stopLoop

/**
 * 一轮在跑时的前台服务：只是让系统知道这个进程在做用户看得见的事，[io.github.miyu_agent.litemiyu.engine.Engine]
 * 照旧由 Application 持有，不在这里。通知上是「LiteMiyu 正在工作」、在跑的会话的标题和「停止」（停那个会话这一轮）；
 * 几个会话在跑时写「N 个会话正在工作」、没有「停止」，点了进应用。
 * 起停由 [TurnGuard] 经 [show]、[hide] 决定；不常驻：START_NOT_STICKY，系统结束了它不会再自己起来。
 *
 * 起和停可能挨得很近（一轮很快就完了）：startForegroundService 以后服务必须先 startForeground，所以
 * [onStartCommand] 总是先 startForeground，再看 [wanted]，已经不要了就马上停。
 */
class WorkService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    // 通知上的字照 AppLanguage 定下来的那一种（docs/04-多语言.md）
    private val localized = arrayOfNulls<Pair<java.util.Locale, android.content.res.Resources>>(1)

    override fun getResources(): android.content.res.Resources = AppLanguage.resources(this, super.getResources(), localized)

    override fun onCreate() {
        super.onCreate()
        running = this
    }

    override fun onDestroy() {
        if (running === this) running = null
        super.onDestroy()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP_TURN) {
            // 只有一个会话在跑时通知上才有「停止」，停的是它（几个在跑时点通知进应用，不一下全停）
            intent.getStringExtra(Notices.EXTRA_SESSION)?.let { (application as LiteMiyuApp).engine.cancel(it) }
            return START_NOT_STICKY
        }
        if (intent?.action == ACTION_STOP_LOOP) {
            // 通知上的「停止循环」：同输入框上面那一格点开的「停止循环」（核心能当场停的当场停）
            intent.getStringExtra(Notices.EXTRA_SESSION)?.let { (application as LiteMiyuApp).engine.stopLoop(it) }
            return START_NOT_STICKY
        }
        if (intent?.action == ACTION_CANCEL_INSTALL) {
            (application as LiteMiyuApp).platform.linux.cancelCurrent()
            return START_NOT_STICKY
        }
        post(note)
        if (!wanted) {
            // 一轮已经完了（或者是系统重建的服务）：不留着。
            finish()
        }
        return START_NOT_STICKY
    }

    private fun post(note: WorkNote) {
        // Android 14 起前台服务要带类型：specialUse（应用不上 Google Play，用途写在清单的属性里）。ServiceCompat 在旧版本上
        // 不带类型。
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        ServiceCompat.startForeground(this, Notices.ID_WORKING, Notices.working(this, note), type)
    }

    private fun finish() {
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    companion object {
        const val ACTION_STOP_TURN = "io.github.miyu_agent.litemiyu.STOP_TURN"
        const val ACTION_CANCEL_INSTALL = "io.github.miyu_agent.litemiyu.CANCEL_INSTALL"
        const val ACTION_STOP_LOOP = "io.github.miyu_agent.litemiyu.STOP_LOOP"
        private const val TAG = "LiteMiyu"

        // 只在主线程上读写（服务的回调、TurnGuard 都在主线程）。
        private var running: WorkService? = null
        private var wanted = false
        private var note = WorkNote(1, null, null)

        /** 起服务、或者换通知上写的。在应用在前台、用户刚点了发送时调（Android 12 起后台不许起前台服务）。 */
        fun show(context: Context, now: WorkNote) {
            wanted = true
            note = now
            val s = running
            if (s != null) {
                s.post(now)
                return
            }
            val intent = Intent(context, WorkService::class.java)
            try {
                ContextCompat.startForegroundService(context, intent)
            } catch (e: IllegalStateException) {
                // Android 12 起应用在后台时不许起前台服务（ForegroundServiceStartNotAllowedException 是它的子类）。
                // 一轮总是用户在前台点了发送才开始的，走到这里说明一轮开始以前应用就到了后台；唤醒锁照样拿着。
                Log.w(TAG, "foreground service not started: $e")
            }
        }

        fun hide() {
            wanted = false
            running?.finish()
        }
    }
}
