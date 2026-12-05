package io.github.miyu_agent.litemiyu.ui.chat

/**
 * 输入框上面那一叠里在收的还要让出来多少、在长的还要再吃掉多少（像素）：每个在收的 [Unfold] 排版时记下自己现在的高（收完就是这么多让出来），
 * 跟随器在视口变矮的那一帧读总数（[Reveal.hide]：同时有在收的，长出来的那截只藏不推，等它收的时候露出来）。外面那一层在收的，里面的不另记
 * （那截已经算在外面那一层里）。在长的（[Unfold] 出来、提问的抽屉换上来，[io.github.miyu_agent.litemiyu.ui.asking.AskSlot]）记下长完还差多少，
 * 跟随器在视口变高的那一帧读（[Reveal.fall]：同时有在长的，跟着输入区落回的那一截不超过它长完以后还会顶回来的，正文不先落再被顶回去）。
 * 只在主线程上读写（排版、跟随器的对账都在主线程）。
 */
object DockMotion {
    private val left = HashMap<Any, Int>()
    private val more = HashMap<Any, Int>()

    /** 每一样吃掉的垫的空白记在谁的账上（[DockLedger]）。 */
    val ledger = DockLedger()

    /** [owner] 这一块收完还要让出来 [px]（不在收的记 0）。 */
    fun set(owner: Any, px: Int) {
        if (px > 0) left[owner] = px else left.remove(owner)
    }

    /** [owner] 这一块长完还要再吃掉 [px]（不在长的记 0）。 */
    fun setGrowing(owner: Any, px: Int) {
        if (px > 0) more[owner] = px else more.remove(owner)
    }

    fun clear(owner: Any) {
        left.remove(owner)
        more.remove(owner)
    }

    /** [owner] 这一块没了（拿掉、换会话）：不再记它。 */
    fun gone(owner: Any) {
        left.remove(owner)
        more.remove(owner)
        ledger.drop(owner)
    }

    /** 这一叠里在收的加起来还要让出来多少。 */
    fun shrinking(): Int = left.values.sum()

    /** 这一叠里在长的、提问的抽屉加起来还要再吃掉多少。 */
    fun growing(): Int = more.values.sum()
}
