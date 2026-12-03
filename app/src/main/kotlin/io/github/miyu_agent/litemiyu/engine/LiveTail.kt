package io.github.miyu_agent.litemiyu.engine

/** [Engine.live] 的判断：这一次只是正在长的那一块（回答、或者在进行的那一段时间线）变了吗。 */
internal object LiveTail {
    /**
     * [prev] 是上一次交出去的会话，[now]、[items] 是这一次的。会话别的格子都一样、行数一样、除了最后一行以外每一行都是
     * 同一个实例、最后一行是同一个 key 的正在长的回答、或者同一个 key 的在进行的一段时间线（在想的字、新来的一步）：交回 true（只换 [Engine.live]）。
     */
    fun onlyTailChanged(prev: OpenSession, now: OpenSession, items: List<ChatItem>): Boolean {
        val old = prev.items
        if (old.size != items.size || items.isEmpty()) return false
        val last = items.size - 1
        val was = old[last]
        val now0 = items[last]
        val growing = (was is ChatItem.Answer && was.live && now0 is ChatItem.Answer && now0.live) ||
            (was is ChatItem.Steps && was.live && now0 is ChatItem.Steps && now0.live && was.turnRunning == now0.turnRunning)
        if (!growing || was.key != now0.key) return false
        for (k in 0 until last) if (old[k] !== items[k]) return false
        return prev.copy(items = items) == now.copy(items = items)
    }
}
