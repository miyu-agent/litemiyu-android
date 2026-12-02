package io.github.miyu_agent.litemiyu.engine

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 「有变化了」的通知并成最多每 [intervalMs] 一次的 [flush]：第一次马上交，之后的攒到间隔满了再交一次。
 *
 * 只能在 [scope] 的那一条线程上调（Engine 的单线程），所以不加锁。[now] 是单调的时钟（毫秒）。
 */
class Throttle(
    private val scope: CoroutineScope,
    private val intervalMs: Long,
    private val now: () -> Long,
    private val flush: () -> Unit,
) {
    private var last = Long.MIN_VALUE / 2
    private var scheduled: Job? = null

    /** 有变化了。 */
    fun poke() {
        if (scheduled != null) return
        val wait = last + intervalMs - now()
        if (wait <= 0) {
            fire()
        } else {
            scheduled = scope.launch {
                delay(wait)
                scheduled = null
                fire()
            }
        }
    }

    /** 马上交（一轮结束、换会话时），取消攒着的那一次。 */
    fun flushNow() {
        scheduled?.cancel()
        scheduled = null
        fire()
    }

    private fun fire() {
        last = now()
        flush()
    }
}
