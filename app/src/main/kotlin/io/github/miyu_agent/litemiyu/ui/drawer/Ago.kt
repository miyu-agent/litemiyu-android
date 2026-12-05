package io.github.miyu_agent.litemiyu.ui.drawer

/**
 * 抽屉里每个会话右端那一格「最后活动的时间」怎么写（docs/02 第三节的 2）：一分钟以内「刚才」（同终端），一天以内「19 分钟前」这样的
 * （系统的写法，跟着系统的语言），更早的写日期。纯的：现在的时刻由调用的一方给（抽屉每次打开、开着时每 [TICK_MS] 毫秒重给一次），
 * 不在这里读钟，JVM 测试守着。原来算字时自己读钟、算一次就缓存，过了几分钟再打开还是「刚才」。
 */
internal object Ago {
    enum class Kind { JUST_NOW, RELATIVE, DATE }

    /** 写成哪一种。比现在还晚的（手机的时间往回调过）写日期。 */
    fun kind(at: Long, now: Long): Kind {
        val d = now - at
        return when {
            d in 0 until MINUTE -> Kind.JUST_NOW
            d in 0 until DAY -> Kind.RELATIVE
            else -> Kind.DATE
        }
    }

    /** 三种各怎么写（界面上用系统的 `DateUtils`，测试里换成假的）。 */
    interface Words {
        fun justNow(): String
        fun relative(at: Long, now: Long): String
        fun date(at: Long): String
    }

    fun text(at: Long, now: Long, words: Words): String = when (kind(at, now)) {
        Kind.JUST_NOW -> words.justNow()
        Kind.RELATIVE -> words.relative(at, now)
        Kind.DATE -> words.date(at)
    }

    /** 抽屉开着时多久重算一次。 */
    const val TICK_MS = 60_000L

    private const val MINUTE = 60_000L
    private const val DAY = 24 * 60 * MINUTE
}
