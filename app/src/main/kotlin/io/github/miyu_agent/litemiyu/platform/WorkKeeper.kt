package io.github.miyu_agent.litemiyu.platform

import android.content.Context
import android.os.PowerManager
import android.os.SystemClock
import io.github.miyu_agent.litemiyu.engine.CoreStatus
import io.github.miyu_agent.litemiyu.engine.Engine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * 把 [TurnGuard] 接到 Engine 和系统上：Engine 每交出一次新状态就告诉它（有一轮在跑、核心在不在、会话标题），
 * 唤醒锁用 PowerManager 的 `PARTIAL_WAKE_LOCK`（不计次数、带超时），前台服务是 [WorkService]。
 * 有一轮在跑时每 [TurnGuard.TICK_MS] 查一次「是不是太久没有新内容」。[scope] 是主线程的。
 */
class WorkKeeper(context: Context, engine: Engine, private val scope: CoroutineScope, private val log: (String) -> Unit) {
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
            override fun show(title: String?) = WorkService.show(app, title)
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
            // 流式时正在长的那一块只换 engine.live（不换 open）：也算有新内容。
            combine(engine.open, engine.core, engine.live) { s, core, _ -> Triple(s.running, core is CoreStatus.Ready, s.title) }
                .collect { (running, alive, title) ->
                    val was = guard.isActive
                    guard.onState(running, alive, title)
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
