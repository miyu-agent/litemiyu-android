package io.github.miyu_agent.litemiyu.ui.drawer

/**
 * 抽屉的多选（照 miyu-web `src/model/select.js`，`ui/sidebar.js` 的 `select`、`pick`，全选照 `ui/sessions-page.js`）：在不在多选、
 * 勾了哪些、上一次点的（连选从它起）。纯的，每一步交回新的一份，不碰界面，JVM 测试守着。
 *
 * 手机上没有 `Shift`：多选时长按一行就是 miyu-web 的 `Shift` 点（[range]），把上一次点的和这一行之间的都勾上。
 */
data class Picking(val on: Boolean = false, val ids: Set<String> = emptySet(), val anchor: String? = null) {
    /** 进多选；[first] 给了的同时勾上它（长按菜单里的「选择」），连选从它起。 */
    fun enter(first: String? = null): Picking = Picking(true, setOfNotNull(first), first)

    /** 出多选：勾的都清掉（miyu-web `select(false)`）。 */
    fun exit(): Picking = Picking()

    /** 点一行：没勾的勾上，勾了的去掉。 */
    fun toggle(id: String): Picking = copy(ids = if (id in ids) ids - id else ids + id, anchor = id)

    /**
     * 连选（miyu-web 的 `Shift` 点，`range`）：上一次点的和 [id] 之间，含两头，照列表 [order] 的先后都勾上；上一次点的不在表里的
     * （没点过、被搜索筛掉了）只勾这一行。
     */
    fun range(order: List<String>, id: String): Picking {
        val a = anchor?.let(order::indexOf) ?: -1
        val b = order.indexOf(id)
        val add = if (a < 0 || b < 0) listOf(id) else order.subList(minOf(a, b), maxOf(a, b) + 1)
        return copy(ids = ids + add, anchor = id)
    }

    /** 全选：换成列着的这些（搜索框里有字时就是搜出来的那些，miyu-web 全部会话页的 `this.shown()`）。 */
    fun all(shown: List<String>): Picking = copy(ids = shown.toSet())

    /** 别处删掉了、列表里没了的不再勾着（miyu-web `render` 里同一条）。 */
    fun keep(existing: Set<String>): Picking = if (ids.all { it in existing }) this else copy(ids = ids.filterTo(LinkedHashSet()) { it in existing })
}
