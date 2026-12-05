package io.github.miyu_agent.litemiyu.ui.drawer

import io.github.miyu_agent.litemiyu.engine.SessionActivity
import io.github.miyu_agent.litemiyu.engine.Unseen
import java.util.Calendar
import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 抽屉里「最后活动的时间」的写法（[Ago]）和标题前面那一格让不让出来（[Lead]）。 */
class AgoTest {
    /** 假的写法：看得出走的是哪一支、用的是哪个现在。带中文和表情，只当字比。 */
    private val words = object : Ago.Words {
        override fun justNow() = "刚才🙂"
        override fun relative(at: Long, now: Long) = "${(now - at) / MIN} 分钟前"
        override fun date(at: Long) = "日期@$at"
    }

    @Test
    fun withinAMinuteIsJustNowThenMinutesThenADate() {
        val at = 1_000_000_000_000L
        assertEquals("刚才🙂", Ago.text(at, at, words))
        assertEquals("刚才🙂", Ago.text(at, at + MIN - 1, words))
        assertEquals("1 分钟前", Ago.text(at, at + MIN, words))
        assertEquals("1439 分钟前", Ago.text(at, at + DAY - 1, words))
        assertEquals("日期@$at", Ago.text(at, at + DAY, words))
    }

    @Test
    fun theSameSessionReadsDifferentlyWhenTheDrawerOpensLater() {
        // 真机上看到的：三分钟以前活动的会话仍写「刚才」。字只看给它的现在，换一个现在就换字
        val at = 1_700_000_000_000L
        assertEquals("刚才🙂", Ago.text(at, at + 20_000, words))
        assertEquals("3 分钟前", Ago.text(at, at + 3 * MIN + 20_000, words))
        assertEquals("19 分钟前", Ago.text(at, at + 19 * MIN, words))
    }

    @Test
    fun crossingMidnightGoesByElapsedTimeNotTheCalendarDay() {
        // 12 月 4 日 23:59 活动的，12 月 5 日 00:02 打开：三分钟前；第二天 23:59 打开：满一天，写日期
        val zone = TimeZone.getTimeZone("Asia/Shanghai")
        val at = Calendar.getInstance(zone).apply { clear(); set(2026, Calendar.DECEMBER, 4, 23, 59, 0) }.timeInMillis
        val after = Calendar.getInstance(zone).apply { clear(); set(2026, Calendar.DECEMBER, 5, 0, 2, 0) }.timeInMillis
        assertEquals("3 分钟前", Ago.text(at, after, words))
        assertEquals(Ago.Kind.DATE, Ago.kind(at, at + DAY))
    }

    @Test
    fun laterThanNowWritesTheDate() {
        // 手机的时间往回调过：不写「-3 分钟前」
        assertEquals(Ago.Kind.DATE, Ago.kind(at = 5 * MIN, now = 2 * MIN))
    }

    @Test
    fun theLeadOnlyTakesRoomWhenThereIsSomethingToShow() {
        assertNull(Lead.of(null, null, mail = false))
        assertNull(Lead.of(null, SessionActivity(), mail = false))
        // 只开着循环的：循环写在右端，前面不让
        assertNull(Lead.of(null, SessionActivity(looping = true), mail = false))
        for (a in listOf(
            SessionActivity(running = true),
            SessionActivity(waiting = true),
            SessionActivity(jobs = 1),
            SessionActivity(unseen = Unseen.DONE),
            SessionActivity(unseen = Unseen.FAILED),
        )) {
            assertEquals(Lead.Mark(a, false), Lead.of(null, a, mail = false))
        }
        assertEquals(Lead.Mark(null, true), Lead.of(null, null, mail = true))
        // 多选时一律是勾选框，在跑的也是
        assertEquals(Lead.Check(false), Lead.of(false, SessionActivity(running = true), mail = false))
        assertEquals(Lead.Check(true), Lead.of(true, null, mail = false))
    }

    private companion object {
        const val MIN = 60_000L
        const val DAY = 24 * 60 * MIN
    }
}
