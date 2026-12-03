package io.github.miyu_agent.litemiyu.engine

import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// Engine 里察觉「在后台被系统冻住过」的那几个方法（[FreezeWatch]）：一轮在跑时每秒一次心跳，一轮结束就停（不常驻耗电）。
// 和 Engine.kt 是一个东西，只是分开放（Engine.kt 不超过 400 行）；线程的规矩同 Engine：状态只在 scope 的那一条线程上改。

/** 一轮开始：起心跳。 */
internal fun Engine.startHeartbeat() {
    heartbeat?.cancel()
    freezeWatch.start(realtime(), isForeground())
    heartbeat = scope.launch {
        while (true) {
            delay(FreezeWatch.BEAT_MS)
            val gap = freezeWatch.beat(realtime(), isForeground()) ?: continue
            log("frozen in the background for ${gap / 1000}s")
            recordFreeze(gap)
        }
    }
}

/** 一轮结束、核心不在了：停心跳。 */
internal fun Engine.stopHeartbeat() {
    freezeWatch.stop()
    heartbeat?.cancel()
    heartbeat = null
}

/**
 * 记下当前会话被冻住过 [lengthMs]：同一个会话只提示一次（提示还在的时候再被冻住，时长加上去）。
 * debug 包里的入口也走这里（模拟器不会冻结应用）。
 */
fun Engine.noteFreeze(lengthMs: Long) {
    scope.launch { recordFreeze(lengthMs) }
}

/** 看过了被冻住的提示。 */
fun Engine.dismissFreeze() {
    scope.launch { _freeze.value = null }
}

private fun Engine.recordFreeze(lengthMs: Long) {
    val id = session.sessionId ?: return
    val now = _freeze.value
    if (now != null && now.sessionId == id) {
        _freeze.value = now.copy(lengthMs = now.lengthMs + lengthMs)
        return
    }
    if (!freezeNoted.add(id)) return
    _freeze.value = FreezeNote(id, lengthMs)
}
