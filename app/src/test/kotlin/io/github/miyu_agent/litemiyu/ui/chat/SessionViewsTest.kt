package io.github.miyu_agent.litemiyu.ui.chat

import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Test

/** 每个会话各自的列表位置和跟随器（docs/02 第十节、第十一节）：切走切回是同一份，不串；留的份数有上限。 */
class SessionViewsTest {
    @Test
    fun switchingBackGivesTheSameView() {
        val v = SessionViews()
        val a = v.of("甲🙂")
        val b = v.of("乙")
        assertNotSame(a, b)
        assertNotSame(a.follower, b.follower)
        assertNotSame(a.follower.state, b.follower.state)
        assertSame(a, v.of("甲🙂"))
        assertSame(b, v.of("乙"))
    }

    @Test
    fun keepsTheMostRecentlyUsed() {
        val v = SessionViews(keep = 2)
        val a = v.of("a")
        val b = v.of("b")
        v.of("a") // a 是最近看过的
        v.of("c") // 挤掉最久没看的 b
        assertSame(a, v.of("a"))
        assertNotSame(b, v.of("b"))
    }
}
