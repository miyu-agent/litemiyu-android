package io.github.miyu_agent.litemiyu.engine

/**
 * 察觉「刚才在后台被系统冻住过」：一轮在跑时每 [BEAT_MS] 走一下心跳（[beat]），用开机以来的时钟
 * （Android 上是 `SystemClock.elapsedRealtime()`，冻住、深睡都照走）。两次心跳之间隔了超过 [gapMs]，并且上一次心跳时应用不在前台
 * （这一段空白是在后台开始的），就是被冻住过：交回停了多久。
 *
 * 为什么看上一次心跳时在不在前台：被冻住的应用要等人回到前台才解冻，解冻后第一次心跳时应用已经在前台了。
 * 在前台时隔得久（例如调试器停住）不算。一轮结束以后（[stop]）不走、不算。
 *
 * 不碰 Android，JVM 测试用虚拟时间测。只在一条线程（Engine 的）上调。
 */
class FreezeWatch(private val gapMs: Long = GAP_MS) {
    private var last: Long? = null
    private var lastForeground = true

    val running: Boolean get() = last != null

    /** 一轮开始：从 [now] 起算。 */
    fun start(now: Long, foreground: Boolean) {
        last = now
        lastForeground = foreground
    }

    /** 一轮结束：不再算。 */
    fun stop() {
        last = null
    }

    /** 心跳。交回这一次察觉到的被冻住的时长（毫秒，扣掉一次心跳本来的间隔）；没有是 null。 */
    fun beat(now: Long, foreground: Boolean): Long? {
        val prev = last ?: return null
        val wasForeground = lastForeground
        last = now
        lastForeground = foreground
        val gap = now - prev
        return if (!wasForeground && gap > gapMs) gap - BEAT_MS else null
    }

    companion object {
        const val BEAT_MS = 1_000L

        /** 隔了这么久才算被冻住（定：15 秒，远超过 1 秒的心跳，系统偶尔的卡顿不算）。 */
        const val GAP_MS = 15_000L
    }
}

/** 这个会话的这一轮在后台被系统暂停过：一共停了多久（毫秒）。 */
data class FreezeNote(val sessionId: String, val lengthMs: Long)
