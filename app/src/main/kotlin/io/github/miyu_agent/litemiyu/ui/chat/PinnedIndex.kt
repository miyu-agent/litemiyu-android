package io.github.miyu_agent.litemiyu.ui.chat

import io.github.miyu_agent.litemiyu.engine.ChatItem

/**
 * 挑钉哪一句（[PinnedPick.pick]）要的两张表：每一行的 key 在第几行（[row]），每一行往前最近的一句你说的话在第几行（[userAtOrBefore]）。
 *
 * 滚动时每一帧都挑一次。原来每一帧都把整份列表建一张表（3000 轮的会话 3 万多行，每帧 4 毫秒多，在主线程上）；现在列表没变的直接用，
 * 变了的（流式时每 50 毫秒交一份新的，多半只是末尾几行变了）从头比到第一处不一样的行，只补那以后的一截。结果和每次现建一样：
 * key 重复的（列表不该有）取最后那一行，同现建；上一份有重复 key 的整份重建。只在主线程上用。
 */
internal class PinnedIndex {
    private var list: List<ChatItem> = emptyList()
    private val at = HashMap<Any, Int>()
    private var user = IntArray(0)
    private var unique = true

    /** 换成 [items] 的表，交回自己。 */
    fun of(items: List<ChatItem>): PinnedIndex {
        if (items === list) return this
        val old = list
        var same = 0
        if (unique) {
            val m = minOf(old.size, items.size)
            while (same < m && alike(old[same], items[same])) same++
        }
        if (same == 0) {
            at.clear()
            unique = true
        } else {
            // 上一份没有重复的 key：后面那截的每个 key 都只指着自己那一行
            for (i in same until old.size) at.remove(old[i].key)
        }
        if (user.size < items.size) user = user.copyOf(maxOf(items.size, user.size * 2))
        for (i in same until items.size) {
            val item = items[i]
            if (at.put(item.key, i) != null) unique = false
            user[i] = if (item is ChatItem.User) i else if (i > 0) user[i - 1] else -1
        }
        list = items
        return this
    }

    /** [key] 那一行在第几行，不在列表里的是 null。 */
    fun row(key: Any): Int? = at[key]

    /** 第 [i] 行和它往前最近的一句你说的话在第几行，没有的是 -1。 */
    fun userAtOrBefore(i: Int): Int = user[i]

    /** 同一行（同一个实例），或者 key 一样、是不是你说的话也一样：两张表里这一行不用改。 */
    private fun alike(a: ChatItem, b: ChatItem): Boolean = a === b || (a.key == b.key && (a is ChatItem.User) == (b is ChatItem.User))
}
