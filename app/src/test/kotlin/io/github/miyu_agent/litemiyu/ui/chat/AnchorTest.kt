package io.github.miyu_agent.litemiyu.ui.chat

import io.github.miyu_agent.litemiyu.ui.chat.Anchor.At
import io.github.miyu_agent.litemiyu.ui.chat.Anchor.Pin
import io.github.miyu_agent.litemiyu.ui.chat.Anchor.anchorAt
import io.github.miyu_agent.litemiyu.ui.chat.Anchor.atBottom
import io.github.miyu_agent.litemiyu.ui.chat.Anchor.clampedScroll
import io.github.miyu_agent.litemiyu.ui.chat.Anchor.followAfter
import io.github.miyu_agent.litemiyu.ui.chat.Anchor.heldFloor
import io.github.miyu_agent.litemiyu.ui.chat.Anchor.padFor
import io.github.miyu_agent.litemiyu.ui.chat.Anchor.pinAt
import io.github.miyu_agent.litemiyu.ui.chat.Anchor.topPad
import org.junit.Assert.assertEquals
import org.junit.Test

/** miyu-web `tests/anchor.test.js` 一条对一条搬过来（测试名照它的原话）。 */
class AnchorTest {
    @Test
    fun `内容变长：停到内容底边，不垫`() {
        assertEquals(At(400f, 0f), anchorAt(200f, 500f, 900f))
    }

    @Test
    fun `内容变短（一段收起）：停在到过的最深处，差的垫在底下`() {
        assertEquals(At(400f, 80f), anchorAt(400f, 500f, 820f))
    }

    @Test
    fun `垫的被新的字填上：垫的跟着少，填满了不垫`() {
        assertEquals(At(400f, 40f), anchorAt(400f, 500f, 860f))
        assertEquals(At(450f, 0f), anchorAt(400f, 500f, 950f))
    }

    @Test
    fun `内容还没一屏高：停在顶上，不垫`() {
        assertEquals(At(0f, 0f), anchorAt(0f, 500f, 300f))
    }

    @Test
    fun `收得少（最新的底边还在视口四成往下）：照旧停在到过的最深处`() {
        assertEquals(At(400f, 80f), anchorAt(400f, 500f, 820f, 200f))
    }

    @Test
    fun `收得多、最新的内容要整个退到视口上面去：视口跟着往上走，最新的底边留在视口四成的地方`() {
        assertEquals(At(100f, 300f), anchorAt(400f, 500f, 300f, 200f))
        assertEquals(At(1000f, 300f), anchorAt(3000f, 500f, 1200f, 200f))
    }

    @Test
    fun `清空过的：跟着往上走也不越过「上下文已清空」那一行`() {
        assertEquals(At(350f, 550f), anchorAt(400f, 500f, 300f, 200f, 350f))
    }

    @Test
    fun `离底边够近才算在底下`() {
        assertEquals(true, atBottom(1000f, 460f, 500f, 48f))
        assertEquals(false, atBottom(1000f, 400f, 500f, 48f))
    }

    @Test
    fun `滚了一下以后跟不跟：往上的不跟，没在跟着的要往下滚到底才接着跟`() {
        assertEquals(false, followAfter(true, -25f, true))
        assertEquals(true, followAfter(true, 0f, true))
        assertEquals(true, followAfter(true, 30f, true))
        assertEquals(false, followAfter(false, 0f, true))
        assertEquals(false, followAfter(false, 1f, true))
        assertEquals(true, followAfter(false, 40f, true))
        assertEquals(false, followAfter(false, 40f, false))
    }

    @Test
    fun `一段正文长过视口：第一行顶到视口最上面（留一点边）就停住`() {
        assertEquals("还没顶到", Pin(900f, false), pinAt(900f, 1000f, 16f))
        assertEquals("顶到了：停在正文开头上面一点", Pin(984f, true), pinAt(1200f, 1000f, 16f))
        assertEquals("没有在写的正文", Pin(1200f, false), pinAt(1200f, null, 16f))
    }

    @Test
    fun `内容变矮被夹回底上的那一下不算人往上滚；人往上滚的不会正好停在底上`() {
        assertEquals(true, clampedScroll(-400f, 2600f, 1800f, 800f))
        assertEquals(false, clampedScroll(-120f, 3000f, 2080f, 800f))
        assertEquals(true, clampedScroll(-300f, 2600f, 1798.82f, 800f))
        assertEquals(false, clampedScroll(-3f, 3000f, 2197f, 800f))
        assertEquals(false, clampedScroll(40f, 3000f, 2200f, 800f))
        assertEquals(false, clampedScroll(0f, 3000f, 2200f, 800f))
    }

    @Test
    fun `从哪算起：真到的比到过的最深处浅 2px 以上的照真到的，浅不到 2px 的照到过的最深处`() {
        assertEquals(900f, heldFloor(900f, 900f))
        assertEquals("比到过的深（还没对）：照到过的", 900f, heldFloor(900f, 960f))
        assertEquals("夹浅了 0.95px：不算往回退", 900f, heldFloor(900f, 899.05f))
        assertEquals("缓着的时候内容变矮，真到的浅一截：停在真到的", 860f, heldFloor(900f, 860f))
    }

    @Test
    fun `能滚到的总比算的浅 0点95px：连着对 90 次，垫的空白不被一点点吃掉`() {
        val view = 600f
        val natural = 1381f
        var floor = 900f
        var at = floor
        repeat(90) {
            val r = anchorAt(heldFloor(floor, at), view, natural)
            at = minOf(r.top, natural - 0.5f + r.pad - (view + 0.45f))
            floor = r.top
        }
        assertEquals(900f, floor)
        assertEquals(119f, padFor(floor, view, natural))
    }

    // 以下是手机上倒着排的列表才有的（网页从上往下排，用不着）

    @Test
    fun `倒着排：不满一屏时最老的那一行顶在最上面，底下垫的正好补满`() {
        // 视口 1700，边距 48；最老的那一行上沿离下沿 600（底下没垫）：要垫 1052
        assertEquals(1052f, topPad(1700f, 48f, 600f, 0f))
        // 已经垫着 1052、它已经顶在最上面：还是 1052（收空白收到这里为止）
        assertEquals(1052f, topPad(1700f, 48f, 1652f, 1052f))
        // 底下新来一行 300：它的上沿被顶高 300，垫的跟着少 300，上面不动
        assertEquals(752f, topPad(1700f, 48f, 1952f, 1052f))
    }

    @Test
    fun `倒着排：满了一屏、超过一屏的不垫`() {
        assertEquals(0f, topPad(1700f, 48f, 1652f, 0f))
        assertEquals(0f, topPad(1700f, 48f, 2400f, 0f))
        // 视口变矮（键盘弹出）1000：垫的先吃掉，剩 52；内容比视口高的吃到 0
        assertEquals(52f, topPad(700f, 48f, 1652f, 1052f))
        assertEquals(0f, topPad(700f, 48f, 1800f, 100f))
    }
}
