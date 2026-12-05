package io.github.miyu_agent.litemiyu.ui.chat

/**
 * 跟着公用的表（[AnimClock]）的拍子做的事：表在走时交来的事留到下一拍做（同一个主人只留最后交来的那一件），表停着时马上做。
 * 只在主线程上用，不加锁。
 */
internal class BeatQueue {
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
