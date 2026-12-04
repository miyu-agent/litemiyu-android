package io.github.miyu_agent.litemiyu.platform

import android.content.Context
import android.os.PowerManager
import android.os.SystemClock
import io.github.miyu_agent.litemiyu.engine.CoreStatus
import io.github.miyu_agent.litemiyu.engine.Engine
import io.github.miyu_agent.litemiyu.linux.LinuxHub
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * 把 [TurnGuard] 接到 Engine 和系统上：会话的标记、核心、新内容变了就告诉它（有没有会话在跑、几个、核心在不在、会话标题），
 * 唤醒锁用 PowerManager 的 `PARTIAL_WAKE_LOCK`（不计次数、带超时），前台服务是 [WorkService]。
 * 有一轮在跑时每 [TurnGuard.TICK_MS] 查一次「是不是太久没有新内容」。[scope] 是主线程的。
 */
class WorkKeeper(context: Context, engine: Engine, linux: LinuxHub, private val scope: CoroutineScope, private val log: (String) -> Unit) {
    private val app = context.applicationContext
    private val wake: PowerManager.WakeLock? = app.getSystemService(PowerManager::class.java)
        ?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "LiteMiyu:turn")
        ?.apply { setReferenceCounted(false) }

    val guard = TurnGuard(
        lock = object : TurnGuard.Lock {
            override fun acquire(timeoutMs: Long) {
                wake?.acquire(timeoutMs)
            }

            override fun release() {
                if (wake?.isHeld == true) wake.release()
                log("turn guard: wake lock released")
            }
        },
        foreground = object : TurnGuard.Foreground {
            override fun show(note: WorkNote) = WorkService.show(app, note)
            override fun stop() {
                WorkService.hide()
                log("turn guard: foreground service stopped")
            }
        },
        now = SystemClock::elapsedRealtime,
    )

    private var ticker: Job? = null

    init {
        scope.launch {
            // 任何一个会话在跑就留着，全都闲了才停；任何一个会话来了新内容（engine.beat，最多一秒一次）都算有新内容。
            // 装 Linux 环境（[LinuxHub.jobs]）也算：同一个服务、同一条通知；进度每变一次都算有新内容
            combine(engine.activity, engine.core, engine.beat, linux.jobs.tasks) { a, core, _, tasks ->
                Triple(WorkNote.of(a), core is CoreStatus.Ready, InstallNote.of(tasks.firstOrNull { it.active }, linux.linux.table))
            }
                .collect { (note, alive, install) ->
                    val was = guard.isActive
                    guard.onState((note?.count ?: 0) > 0, alive, note?.title, note?.count ?: 0, note?.sessionId, note?.turn ?: true, install, note?.loops ?: 0, note?.looping == true, note?.loopOnce == true)
                    if (guard.isActive && !was) log("turn guard: turn started, wake lock taken, foreground service started")
                    follow()
                }
        }
    }

    private fun follow() {
        if (guard.isActive && ticker == null) {
            ticker = scope.launch {
                while (true) {
                    delay(TurnGuard.TICK_MS)
                    val held = guard.lockHeld
                    guard.tick()
                    if (held && !guard.lockHeld) log("turn guard: nothing new for ${guard.idleLimitMs / 60_000} minutes")
                }
            }
        } else if (!guard.isActive) {
            ticker?.cancel()
            ticker = null
        }
    }
}
