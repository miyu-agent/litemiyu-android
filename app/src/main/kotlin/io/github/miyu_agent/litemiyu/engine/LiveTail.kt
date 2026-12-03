package io.github.miyu_agent.litemiyu.engine

/** [Engine.live] 的判断：这一次只是正在长的那一块回答变了吗。 */
internal object LiveTail {
    /**
     * [prev] 是上一次交出去的会话，[now]、[items] 是这一次的。会话别的格子都一样、行数一样、除了最后一行以外每一行都是
     * 同一个实例、最后一行是同一个 key 的正在长的回答：交回 true（只换 [Engine.live]）。
     */
    fun onlyTailChanged(prev: OpenSession, now: OpenSession, items: List<ChatItem>): Boolean {
        val old = prev.items
        if (old.size != items.size || items.isEmpty()) return false
        val last = items.size - 1
        val was = old[last]
        if (was !is ChatItem.Answer || !was.live || was.key != items[last].key) return false
        for (k in 0 until last) if (old[k] !== items[k]) return false
        return prev.copy(items = items) == now.copy(items = items)
    }
}
