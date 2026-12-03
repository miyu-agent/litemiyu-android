package io.github.miyu_agent.litemiyu.ui.chat

import kotlin.math.max
import kotlin.math.min

/**
 * 对话区跟着最新的时停在哪：miyu-web `src/model/anchor.js` 一个函数对一个搬过来（纯函数，测试照它的 `tests/anchor.test.js`）。
 * 坐标照网页：`top` 是视口的上沿在内容里多深（`scrollTop`），`natural` 是内容本来多高（不算垫的），往下为正。
 * 手机上的列表是倒着排的，[Follower] 把它量到的换成这套坐标再问这里。
 *
 * 跟着最新的时视口只往下走、不往回退：内容变短（时间线的一段收起、准备的那一行换掉）时停在到过的最深处，差的高度垫在内容底下，
 * 等接下来的字填上。收得多、最新的内容要整个退到视口上面去的，视口跟着往上走，最新的底边最多退到视口从上往下 `keep` 那么深的地方
 * （2026-10-01 项目主人指出：长的时间线收起到上面去了，视口没跟过去，只剩空白）。
 */
object Anchor {
    data class At(val top: Float, val pad: Float)

    data class Pin(val top: Float, val pinned: Boolean)

    /**
     * 视口停在哪、底下垫多高。[floor] 是跟着最新的时视口到过的最深处，[view] 视口多高，[natural] 内容本来多高，[keep] 最新的内容的底边最多
     * 退到视口从上往下多深（`follow_keep` 乘视口高），[base] 新的一屏从哪起（清空过的那一行）：跟着往上走也不越过它。
     */
    fun anchorAt(floor: Float, view: Float, natural: Float, keep: Float = Float.NEGATIVE_INFINITY, base: Float = 0f): At {
        val held = min(floor, natural - keep)
        val top = maxOf(held, natural - view, base, 0f)
        return At(top, padFor(top, view, natural))
    }

    /**
     * 从哪算起：真到的比到过的最深处浅 2px 以上的照真到的，浅不到 2px 的照到过的最深处（浏览器取整夹浅的那一点不算往回退，W-1300）。
     * 手机上滚动位置不取整，用不上；照搬留着，算法和网页一致。
     */
    fun heldFloor(floor: Float, at: Float): Float = if (at < floor - 2) at else floor

    /**
     * 倒着排的列表（手机上贴着底排）里，「base」的那一行（清空的那一行；最老的那一行，内容不满一屏时靠上就是网页 [anchorAt] 里的 `0`）
     * 要顶在视口最上面（留 [margin]），底下至少垫多高：它的上沿现在离视口下沿 [edge]，底下现在垫着 [pad]。已经顶到或者超过的不用垫（0）。
     */
    fun topPad(view: Float, margin: Float, edge: Float, pad: Float): Float = max(0f, view - margin - edge + pad)

    /** 视口停在 [top]，内容底下要垫多高才滚得到那里。停在顶上的用不着垫：内容不到一屏高时不该多出一截能滚的空白。 */
    fun padFor(top: Float, view: Float, natural: Float): Float = if (top > 0) max(0f, top + view - natural) else 0f

    /**
     * 一段正文长过视口时停在哪：跟着最新的要去的地方 [target] 超过了正文的开头 [start]（留 [margin] 的边），就停在开头上面一点，
     * 后面的字在下面接着长。没有在写的正文 [start] 是 null。
     */
    fun pinAt(target: Float, start: Float?, margin: Float): Pin {
        if (start == null) return Pin(target, false)
        val stop = max(0f, start - margin)
        return if (target > stop) Pin(stop, true) else Pin(target, false)
    }

    /** 离底边够不够近，算在底下。 */
    fun atBottom(scrollHeight: Float, scrollTop: Float, clientHeight: Float, near: Float): Boolean = scrollHeight - scrollTop - clientHeight < near

    /**
     * 人滚了一下以后跟不跟：往上滚的不跟；在跟着的不往上、还在底下就接着跟；没在跟着的要真往下滚（[delta] 往下为正）、到了底才接着跟（W-1076）。
     */
    fun followAfter(following: Boolean, delta: Float, bottom: Boolean): Boolean = delta >= -1 && bottom && (following || delta > 1)

    /** 这一下是不是内容变矮时被夹回底上的（不算人往上滚）：往上挪、挪完正好在滚动范围的底上（差 2px 以内）。 */
    fun clampedScroll(delta: Float, scrollHeight: Float, scrollTop: Float, clientHeight: Float): Boolean =
        delta < -1 && scrollHeight - scrollTop - clientHeight < 2
}
