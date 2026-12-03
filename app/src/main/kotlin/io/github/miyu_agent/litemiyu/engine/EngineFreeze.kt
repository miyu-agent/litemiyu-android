package io.github.miyu_agent.litemiyu.engine

import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// Engine 里察觉「在后台被系统冻住过」的那几个方法（[FreezeWatch]）：一轮在跑时每秒一次心跳，一轮结束就停（不常驻耗电）。
// 和 Engine.kt 是一个东西，只是分开放（Engine.kt 不超过 400 行）；线程的规矩同 Engine：状态只在 scope 的那一条线程上改。

/** 一轮开始：起心跳（已经有一轮在跑、心跳在走的不重起）。 */
internal fun Engine.startHeartbeat() {
    if (heartbeat != null) return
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

/** 所有会话都不在跑了、核心不在了：停心跳。 */
internal fun Engine.stopHeartbeat() {
    freezeWatch.stop()
    heartbeat?.cancel()
    heartbeat = null
}

/**
 * 记下在跑的会话被冻住过 [lengthMs]：同一个会话只提示一次（提示还在的时候再被冻住，时长加上去）。
 * debug 包里的入口也走这里（模拟器不会冻结应用）。
 */
fun Engine.noteFreeze(lengthMs: Long) {
    scope.launch { recordFreeze(lengthMs) }
}

/** 看过了（正在看的会话的）被冻住的提示。 */
fun Engine.dismissFreeze() {
    scope.launch {
        view.id?.let { freezeNotes.remove(it) }
        showFreeze()
    }
}

/** 正在看的会话的提示交给页面。 */
internal fun Engine.showFreeze() {
    val note = view.id?.let { freezeNotes[it] }
    if (note != _freeze.value) _freeze.value = note
}

/** 被冻住的时候在跑的每个会话各记一笔（debug 入口没有在跑的会话时记在正在看的会话上）。 */
private fun Engine.recordFreeze(lengthMs: Long) {
    val ids = all().filter { it.session.running }.mapNotNull { it.id }.ifEmpty { listOfNotNull(view.id) }
    for (id in ids) {
        val now = freezeNotes[id]
        if (now != null) {
            freezeNotes[id] = now.copy(lengthMs = now.lengthMs + lengthMs)
        } else if (freezeNoted.add(id)) {
            freezeNotes[id] = FreezeNote(id, lengthMs)
        }
    }
    showFreeze()
}
