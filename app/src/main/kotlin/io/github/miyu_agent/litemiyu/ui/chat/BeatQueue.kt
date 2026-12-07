package io.github.miyu_agent.litemiyu.ui.chat

/**
 * 跟着公用的表（[AnimClock]）的拍子做的事：表在走时交来的事留到下一拍做（同一个主人只留最后交来的那一件），表停着时马上做。
 * 只在主线程上用，不加锁。
 */
internal class BeatQueue {
    companion object {
        /** 一拍多长（毫秒）。 */
        const val PERIOD_MS = 1000L / AnimClock.FPS

        /** 帧来得比该走的那一拍早多少还算这一拍（刷新率最高 120 Hz 时半帧约 4 毫秒）。 */
        const val EARLY_MS = 4L

        /** 帧的时间 [frame]（毫秒）这一帧该不该走一拍：[due] 是该走的那一拍（-1：还没走过）。 */
        fun isDue(frame: Long, due: Long): Boolean = due < 0 || frame >= due - EARLY_MS

        /** 在 [frame] 走了一拍以后下一拍该在哪：照拍子往后排；落后超过一拍（切到后台、卡了一下）从这一帧重新数。 */
        fun nextDue(frame: Long, due: Long): Long = if (due < 0 || frame - due >= PERIOD_MS) frame + PERIOD_MS else due + PERIOD_MS
    }

    /** 表在走。 */
    var ticking = false
        private set

    private val due = LinkedHashMap<Any, () -> Unit>()

    /** 交一件事：表在走时留到下一拍，同一个 [owner] 换成这一件；不然马上做。 */
    fun post(owner: Any, action: () -> Unit) {
        if (ticking) due[owner] = action else action()
    }

    /** 表开始走。 */
    fun start() {
        ticking = true
    }

    /** 这一拍到了：留着的照交来的先后做完。 */
    fun beat() {
        if (due.isEmpty()) return
        val all = due.values.toList()
        due.clear()
        for (a in all) a()
    }

    /** 表停了：留着的马上做，之后交来的都马上做。 */
    fun stop() {
        ticking = false
        beat()
    }
}
