package io.github.miyu_agent.litemiyu.ui.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 视口变高的那几帧只露、不推（[Reveal]，docs/02 第十一节第 19 条）。数取自帮手七十七在模拟器上逐帧量到的（logs/trace-hl-b1x5-1、
 * trace-sm-pre-1、trace-sm-b1-1 的 Q 行）。
 */
class RevealTest {
    @Test
    fun `键盘在收、这一帧视口还没变（dv 是 0）：还没滑上来的不照键盘的进度缩`() {
        // 改前：117 照 873/910 缩成 112，正文被提前推上来 5 像素，之后视口变高时再落回
        assertEquals(117f, Reveal.keyboardGlide(117f, left0 = 910, left = 873, dv = 0, closing = true))
    }

    @Test
    fun `键盘在收、最后一截视口不动、键盘停了：还没滑上来的不一下归零`() {
        assertEquals(40f, Reveal.keyboardGlide(40f, left0 = 60, left = 0, dv = 0, closing = true))
    }

    @Test
    fun `键盘在弹出：还没滑上来的照键盘的进度缩，和键盘同时停`() {
        assertEquals(50f, Reveal.keyboardGlide(100f, left0 = 400, left = 200, dv = -200, closing = false))
        assertEquals(0f, Reveal.keyboardGlide(100f, left0 = 40, left = 0, dv = -40, closing = false))
        // 剩下不到半个像素的当成 0
        assertEquals(0f, Reveal.keyboardGlide(1f, left0 = 400, left = 100, dv = -1, closing = false))
    }

    @Test
    fun `视口变高的那一帧（不论键盘往哪走）不缩、键盘没在动的不缩`() {
        assertEquals(80f, Reveal.keyboardGlide(80f, left0 = 400, left = 300, dv = 37, closing = false))
        assertEquals(80f, Reveal.keyboardGlide(80f, left0 = 0, left = 0, dv = 0, closing = false))
        assertEquals(0f, Reveal.keyboardGlide(0f, left0 = 400, left = 300, dv = 0, closing = false))
    }

    @Test
    fun `键盘在收时那一叠跟着长出来、垫的空白不够：吃不掉的藏到下沿外面，不往上推正文`() {
        // 发长话那一段：每帧先 dv=-4（运行状态行长了），再 dv=+37（键盘下去）；没有垫的空白，原来 4 像素每帧把正文往上推，累到 54
        assertEquals(4, Reveal.hide(shrink = 4, ate = 0, keyboardLeft = 873, closing = true))
        assertEquals(2, Reveal.hide(shrink = 12, ate = 10, keyboardLeft = 873, closing = true))
        assertEquals(0, Reveal.hide(shrink = 12, ate = 12, keyboardLeft = 873, closing = true))
    }

    @Test
    fun `键盘弹出、键盘没在动时出来的东西照第 18 条把正文顶上去，不藏`() {
        assertEquals(0, Reveal.hide(shrink = 120, ate = 0, keyboardLeft = 600, closing = false))
        assertEquals(0, Reveal.hide(shrink = 120, ate = 0, keyboardLeft = 0, closing = true))
    }

    @Test
    fun `那一叠里同时有在收的：长出来的那截藏到它收完要让出来的为止，多的照第 18 条顶上去`() {
        // 键盘开着连着撤三条排着的话：字回到输入框、输入框多一行（69），三条各 132 像素在收：全藏，收的时候露出来
        assertEquals(69, Reveal.hide(shrink = 69, ate = 0, keyboardLeft = 0, closing = false, dockShrinking = 396))
        // 垫的空白先吃掉，剩下的才藏
        assertEquals(29, Reveal.hide(shrink = 69, ate = 40, keyboardLeft = 0, closing = false, dockShrinking = 396))
        // 撤回一条三行的话：输入框多两行（138），那一条只让出 132：藏 132，多的 6 顶上去
        assertEquals(132, Reveal.hide(shrink = 138, ate = 0, keyboardLeft = 0, closing = false, dockShrinking = 132))
        // 没有在收的：不藏
        assertEquals(0, Reveal.hide(shrink = 138, ate = 0, keyboardLeft = 0, closing = false, dockShrinking = 0))
        // 键盘在收的照旧全藏
        assertEquals(138, Reveal.hide(shrink = 138, ate = 0, keyboardLeft = 500, closing = true, dockShrinking = 10))
    }

    @Test
    fun `键盘在收时运行状态行跟着长出来吃掉的空白记在那一叠上，不记在键盘上`() {
        assertTrue(Reveal.keyboardAte(kb = true, closing = false))
        // 发出去那一下：键盘在收、运行状态行跟着长出来，吃掉 26 像素；原来记在键盘上，下次键盘收起时多垫回 26，正文停高了一截
        assertFalse(Reveal.keyboardAte(kb = true, closing = true))
        assertFalse(Reveal.keyboardAte(kb = false, closing = false))
    }

    @Test
    fun `放得下了只垫到最老的那一行顶在最上面，一轮刚结束时都垫`() {
        // 键盘收起、内容放得下了：只垫 30，多的落下去
        assertEquals(30, Reveal.fitRest(rest = 108, fitPad = 30f, padGoal = 0, glide = 0f, settling = false))
        // 一轮刚结束、运行状态行收回去（收尾行同时在长、「ok」一次给完）：都垫，不先落（真机上先往下 26 再往上 40）
        assertEquals(108, Reveal.fitRest(rest = 108, fitPad = -64f, padGoal = 0, glide = 0f, settling = true))
        assertEquals(0, Reveal.fitRest(rest = 108, fitPad = -64f, padGoal = 0, glide = 0f, settling = false))
        assertEquals(108, Reveal.fitRest(rest = 108, fitPad = null, padGoal = 0, glide = 0f, settling = false))
    }

    @Test
    fun `视口在变高：dv 大于 0，或者键盘在收`() {
        assertTrue(Reveal.growing(dv = 37, keyboardLeft = 0, closing = false))
        assertTrue(Reveal.growing(dv = 0, keyboardLeft = 873, closing = true))
        assertTrue(Reveal.growing(dv = -4, keyboardLeft = 873, closing = true))
        assertFalse(Reveal.growing(dv = 0, keyboardLeft = 0, closing = true))
        assertFalse(Reveal.growing(dv = -40, keyboardLeft = 300, closing = false))
    }

    @Test
    fun `一轮在跑、那一叠收回去：顶上去的那一截落回，最老的那一行在视口里时不落过它`() {
        // 子代理状态行整块没了（168），最老的那一行要垫 172 才顶在最上面：一像素都不落，全垫（原来落 168、下面空出一截）
        assertEquals(0, Reveal.fall(room = 168, ate = 0, basePad = 172, padGoal = 0))
        // 只差 40 就顶到最上面：落 128、垫 40
        assertEquals(128, Reveal.fall(room = 168, ate = 0, basePad = 40, padGoal = 0))
        // 内容长过一屏（最老的那一行不在视口里）：照第 18 条，只垫回吃掉的
        assertEquals(68, Reveal.fall(room = 168, ate = 100, basePad = 0, padGoal = 0))
        assertEquals(0, Reveal.fall(room = 50, ate = 100, basePad = 0, padGoal = 0))
    }

    @Test
    fun `视口变高的同时有在长的：落回的不超过它长完以后会顶回来的`() {
        // 帮手九十二的日志（h92/logs/trace-askkb3-b1-1，t=7429739 那一帧）：键盘开着时提问的抽屉出来，键盘最后一截视口 +29，
        // 键盘没吃过垫的空白（ate 0），抽屉还要再长 221+169+28+5 = 423：原来落 29、抽屉接着长又顶回 28；现在一像素都不落，垫着等抽屉吃掉
        assertEquals(29, Reveal.fall(room = 29, ate = 0, basePad = 0, padGoal = 0))
        assertEquals(0, Reveal.fall(room = 29, ate = 0, basePad = 0, padGoal = 0, growing = 423))
        // 视口多出来的比它还要长的多：多的那一截照旧落（变完以后真空出来的）
        assertEquals(68, Reveal.fall(room = 168, ate = 0, basePad = 0, padGoal = 0, growing = 100))
        // 先垫回吃掉的，再留它要吃的
        assertEquals(18, Reveal.fall(room = 168, ate = 50, basePad = 0, padGoal = 0, growing = 100))
        // 不满一屏、最老的那一行在视口里：至少垫它那么多，再照旧只垫到最老的那一行顶在最上面
        assertEquals(97, Reveal.baseGrow(all = 97, base = 0, pad = 0, growing = 120))
        assertEquals(40, Reveal.baseGrow(all = 97, base = 0, pad = 0, growing = 40))
        assertEquals(60, Reveal.baseGrow(all = 97, base = 80, pad = 20, growing = 40))
        // 放得下了只垫到顶在最上面为止，同时有在长的至少垫它那么多
        assertEquals(30, Reveal.fitRest(rest = 120, fitPad = 30f, padGoal = 0, glide = 0f, settling = false))
        assertEquals(90, Reveal.fitRest(rest = 120, fitPad = 30f, padGoal = 0, glide = 0f, settling = false, growing = 90))
        assertEquals(120, Reveal.fitRest(rest = 120, fitPad = 30f, padGoal = 0, glide = 0f, settling = false, growing = 500))
    }

    @Test
    fun `同一帧视口变高、底下长出东西：视口那一截照长以前的 base 判，长出来的交给对账`() {
        // 帮手八十五的日志（trace-short-b1-cmd1-2，t=5116498 那一帧）：键盘最后一截视口 +97，同一帧回答和时间线长出来 101，
        // 照排完的算 base 只要垫 764（比现在的 768 少：最老的那一行被顶上去 4）。原来照它判「全落」，长出来的又藏着再滑上来：你的那句话往下 97
        val bp = Reveal.before(raw = 764f, own = 101f)
        assertEquals(865, bp)
        assertEquals(97, Reveal.baseGrow(all = 97, base = bp, pad = 768))
        // 改前的判法：一个像素都不垫
        assertEquals(0, Reveal.baseGrow(all = 97, base = 764, pad = 768))
    }

    @Test
    fun `base 那一行不在视口里时是 0，顶过了视口上沿的夹到 0`() {
        assertEquals(0, Reveal.before(raw = null, own = 50f))
        assertEquals(0, Reveal.before(raw = -300f, own = 101f))
        assertEquals(30, Reveal.before(raw = 80f, own = -50f))
        // 这一帧内容没变：同照排完的
        assertEquals(172, Reveal.before(raw = 172f, own = 0f))
    }

    @Test
    fun `视口变高只在键盘收的时候算键盘的，键盘弹出时那一叠在收照那一叠的账`() {
        // 帮手九十二（trace-b1-running2，queue b）：撤回排着的话，键盘弹出（cl=false）的同时那一条收、视口 +24、+3、+6、+6：原来记成键盘的
        assertFalse(Reveal.keyboardGave(kb = true, closing = false))
        assertTrue(Reveal.keyboardGave(kb = true, closing = true))
        assertFalse(Reveal.keyboardGave(kb = false, closing = true))
        // 和视口变矮的那一条对称
        assertTrue(Reveal.keyboardAte(kb = true, closing = false))
        assertFalse(Reveal.keyboardAte(kb = true, closing = true))
    }

    @Test
    fun `视口变高照来源分：那一叠收了的是它的，剩下的键盘在动就是键盘的`() {
        // 帮手一百一十八（实测日志）：上一次收键盘的最后 1 像素和撤回那一条收的头一帧同一帧（dv=+3、那一条收了 3）：整个是那一叠的
        assertEquals(0, Reveal.keyboardRoom(room = 3, kb = true, dockShrunk = 3))
        assertEquals(0, Reveal.keyboardRoom(room = 12, kb = true, dockShrunk = 15))
        // 键盘弹出途中视口高了 2、那一叠没有在收的：键盘的（原来记成那一叠的、账上 0，正文往下 2 再往上）
        assertEquals(2, Reveal.keyboardRoom(room = 2, kb = true, dockShrunk = 0))
        // 键盘收、同一帧那一叠也收了一截：各算各的
        assertEquals(97, Reveal.keyboardRoom(room = 103, kb = true, dockShrunk = 6))
        // 键盘不在动：全是那一叠的（输入框少了一行也算它的）
        assertEquals(0, Reveal.keyboardRoom(room = 69, kb = false, dockShrunk = 0))
        assertEquals(0, Reveal.keyboardRoom(room = 0, kb = true, dockShrunk = 0))
        assertEquals(9, Reveal.shrunk(mapOf("运行状态行 ⏳" to -6, "排着的话" to -3, "提示条" to 4)))
    }

    @Test
    fun `视口比键盘晚一帧：键盘变了以后视口还没变过的那一次也算键盘的`() {
        // 帮手一百一十八（实测日志）：负载高时键盘一帧没了（934 → 0），视口下一帧才变高 694，那一帧键盘已经不动
        assertTrue(Reveal.keyboardMoved(now = false, pending = true))
        assertTrue(Reveal.keyboardMoved(now = true, pending = false))
        assertFalse(Reveal.keyboardMoved(now = false, pending = false))
    }

    @Test
    fun `键盘要弹出来、正在弹出时本该落回的先垫着`() {
        // 撤回排着的话（字放回输入框）：那一条先开始收，键盘还没动（帮手一百一十八：约 10 帧，正文先往下 62 再被顶上去）
        assertTrue(Reveal.keyboardIncoming(coming = true, keyboardLeft = 0, keyboardShown = 0, closing = false))
        // 键盘已经在弹出
        assertTrue(Reveal.keyboardIncoming(coming = false, keyboardLeft = 640, keyboardShown = 294, closing = false))
        // 键盘在收、停着露着、没说要弹出：照常落回
        assertFalse(Reveal.keyboardIncoming(coming = false, keyboardLeft = 300, keyboardShown = 600, closing = true))
        assertFalse(Reveal.keyboardIncoming(coming = true, keyboardLeft = 0, keyboardShown = 934, closing = false))
        assertFalse(Reveal.keyboardIncoming(coming = false, keyboardLeft = 0, keyboardShown = 0, closing = false))
    }

    @Test
    fun `那一叠收让出来的露了键盘藏着的，算键盘吃掉的`() {
        // 撤回排着的话：键盘弹出吃不掉、藏着 12，那一条接着收让出来 1 像素、露出藏着的 1：键盘吃掉了那 1 像素，收键盘时垫回
        assertEquals(1, Reveal.keyboardTook(shown = 1, hiddenKb = 12, dockOwed = 1))
        // 露的是键盘自己收让出来的（那一叠没让）：不算
        assertEquals(0, Reveal.keyboardTook(shown = 20, hiddenKb = 20, dockOwed = 0))
        // 藏着的不是键盘的（新来的字）：不算
        assertEquals(0, Reveal.keyboardTook(shown = 5, hiddenKb = 0, dockOwed = 5))
        assertEquals(4, Reveal.keyboardTook(shown = 9, hiddenKb = 4, dockOwed = 9))
        // 帮手一百一十八（e1 实测，内容长过一屏、底下没空白时撤回）：那一条出来时是把正文顶上去的，账上 0，让出来的拿去露藏着的不算键盘吃的
        // （原来算了，收键盘时多垫回 64，底下空 64）
        assertEquals(0, Reveal.keyboardTook(shown = 4, hiddenKb = 60, dockOwed = 0))
    }

    @Test
    fun `在长的还没长完时只留垫着的不够的那一截，一帧一帧留下的加起来不超过它要长的`() {
        // 帮手一百（rl2 实测）：排着的那一条要长 132，键盘同时在收、每帧视口净变高 40：原来每帧都照「还差多少」整个再留，留下的空白越攒越多
        var padGoal = 0
        var left = 132
        repeat(6) {
            val room = 40
            val more = Reveal.growNeed(left, padGoal)
            val back = Reveal.fall(room, ate = 0, basePad = 0, padGoal = padGoal, growing = more)
            padGoal += room - back
            // 这一帧它长了 22（净变化已经算在 room 里），垫着的它长完以前先吃
            val grew = minOf(22, left)
            left -= grew
            padGoal -= minOf(grew, padGoal)
        }
        assertEquals(0, left)
        // 长完以后垫着的不剩（原来剩下约 100）
        assertEquals(0, padGoal)
        assertEquals(0, Reveal.growNeed(50, 80))
        assertEquals(30, Reveal.growNeed(80, 50))
        assertEquals(80, Reveal.growNeed(80, -5))
    }

    @Test
    fun `在长的那一样吃掉给它留着的空白不记账，只记本来就垫着的`() {
        // 帮手一百 b3 的 trace-rl2-b3-1：键盘在收时排着的那一条在长，给它留了 103（G … pad=103），它接着长吃掉 84、18：都是留着的，账上 0；
        // 原来记成 102，撤回时垫回 102、底下空一截
        assertEquals(84, Reveal.heldFor(84, 103))
        assertEquals(18, Reveal.heldFor(18, 19))
        // 留着的不够：多吃的那一截是本来就垫着的，照常记账
        assertEquals(19, Reveal.heldFor(40, 19))
        assertEquals(0, Reveal.heldFor(40, 0))
        assertEquals(0, Reveal.heldFor(-3, 10))
    }

    @Test
    fun `不在最底下的一行在长：要藏着再滑上来的那一截当场露，最底下那一行不动`() {
        // 帮手一百 AGENTS3：收尾行在叫醒那一行上面长，原来长出来的全藏到下沿外面（glide），叫醒那一行先往下约 150 再滑上来
        assertEquals(40f, Reveal.midShown(40f, 150f))
        // 藏着的里面还有底下新来的（流式的字）：只露在中间长的那一截，剩下的照旧滑上来
        assertEquals(150f, Reveal.midShown(400f, 150f))
        // 最底下那一行自己在长（mid 是 0）、长出来的填进了垫着的空白（glide 不是正的）：不管
        assertEquals(0f, Reveal.midShown(0f, 150f))
        assertEquals(0f, Reveal.midShown(40f, 0f))
        assertEquals(0f, Reveal.midShown(-30f, 150f))
    }

    @Test
    fun `收空白等输入框上面那一叠和键盘都停了再开始`() {
        // 帮手一百 notice：立即发送时排着的那一条在收（还要让出 132）、提示条接着长，原来 release 当场开始，正文先往下 14 再被顶上去
        assertFalse(Reveal.settledForRelease(shrinking = 132, growing = 0, keyboardLeft = 0))
        assertFalse(Reveal.settledForRelease(shrinking = 0, growing = 362, keyboardLeft = 0))
        assertFalse(Reveal.settledForRelease(shrinking = 0, growing = 0, keyboardLeft = 400))
        assertTrue(Reveal.settledForRelease(shrinking = 0, growing = 0, keyboardLeft = 0))
    }

    @Test
    fun `最底下那一行以上长出来的才算在中间长：收尾行在叫醒那一行上面长`() {
        // 帮手一百 AGENTS3（trace-ag-b1-a3-long-3 t=2721250 前后）：上一轮的收尾行在叫醒那一行上面一帧长 15～24，叫醒那一行（最底下）没动
        assertEquals(24f, Reveal.midOf(movedTop = 24f, movedLow = 0f))
        // 同一帧最底下那一行也长了 10（这一轮的收尾行）：中间长的只有 24，最底下的 10 照旧藏着滑上来
        assertEquals(24f, Reveal.midOf(movedTop = 34f, movedLow = 10f))
        // 只有最底下那一行在长（流式的字）、底下新来一行：不算中间
        assertEquals(0f, Reveal.midOf(movedTop = 57f, movedLow = 57f))
        // 上一帧的行这一帧都不在了：不算
        assertEquals(0f, Reveal.midOf(movedTop = 57f, movedLow = null))
        // 合起来：中间长的 24 里要藏的当场露，最底下那一行长的照旧藏着
        assertEquals(24f, Reveal.midShown(Reveal.midOf(34f, 10f), glide = 34f))
    }

    @Test
    fun `叫醒那一行上面新插进来的几行不算中间在长，照旧滑上来`() {
        // 帮手一百二十九 AGENTS7（ftrace-ag-head-a7-short-1 t=700730）：叫醒那一行（最底下）没动，它上面一帧插进来 w4 388、f3 152、t3.0.0 107
        assertEquals(0f, Reveal.midOf(movedTop = 647f, movedLow = 0f, inserted = 647f))
        assertEquals(0f, Reveal.midShown(Reveal.midOf(647f, 0f, 647f), glide = 854f))
        // 同一帧原有的收尾行也长了 24：只有这 24 算中间在长
        assertEquals(24f, Reveal.midOf(movedTop = 671f, movedLow = 0f, inserted = 647f))
        // 🙂 中文的一行刚插进来、还只有 0 高（从 0 长出来）：不影响
        assertEquals(15f, Reveal.midOf(movedTop = 15f, movedLow = 0f, inserted = 0f))
    }
}
