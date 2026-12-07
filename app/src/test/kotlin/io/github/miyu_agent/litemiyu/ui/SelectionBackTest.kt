package io.github.miyu_agent.litemiyu.ui

import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

/**
 * 选了字以后返回键先收选区（docs/02 第二十八节第 14 条）：记「现在开着哪一条浮动工具条」的那一层。
 * 用字符串代替 ActionMode（那是 Android 的抽象类，JVM 测试里造不出来）。
 */
class SelectionBackTest {
    @Test
    fun startsWithNone() {
        assertNull(ModeTracker<String>().current)
    }

    @Test
    fun startedMeansASelectionUntilItFinishes() {
        val t = ModeTracker<String>()
        t.started("a")
        assertSame("a", t.current)
        t.finished("a")
        assertNull(t.current)
    }

    @Test
    fun aNewOneOverlappingTheOldKeepsTheNewUntilItself() {
        // 拖把手、再选一次时新的一条先出来、旧的随后才收：旧的收了不能把新的一条抹掉
        val t = ModeTracker<String>()
        val a = String(charArrayOf('a'))
        val b = String(charArrayOf('b'))
        t.started(a)
        t.started(b)
        t.finished(a)
        assertSame(b, t.current)
        t.finished(b)
        assertNull(t.current)
    }

    @Test
    fun finishingSomethingNeverStartedChangesNothing() {
        val t = ModeTracker<String>()
        t.finished("x")
        assertNull(t.current)
        t.started("y")
        t.finished("x")
        assertSame("y", t.current)
    }
}
