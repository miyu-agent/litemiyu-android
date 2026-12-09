package io.github.miyu_agent.litemiyu.engine

// [Transcript] 里和撤回有关的两样（文件超过 400 行拆出来的）：记下核心给的轮号、撤回以后从开那一轮的那一句起去掉。

/** 核心交来界面发的这一轮的轮号（session/prompt 的回答）：记在开这一轮的那一句上。 */
fun Transcript.markTurn(coreTurn: Long) {
    val at = turnStart.takeIf { it >= 0 && turnStartedAt != null } ?: return
    val u = items.getOrNull(at) as? ChatItem.User ?: return
    if (u.turn == null) items[at] = u.copy(turn = coreTurn)
}

/** 撤回以后：从 [key] 那一行（开那一轮的那一句）起往后全部去掉，交回去掉的几行（找不到这一行的交回空的）。只在没有一轮在跑时调。 */
fun Transcript.dropFrom(key: String): List<ChatItem> {
    val at = items.indexOfFirst { it.key == key }
    if (at < 0) return dropOlderFrom(key)
    closeLive()
    val gone = ArrayList(items.subList(at, items.size))
    while (items.size > at) items.removeAt(items.size - 1)
    val left = items.mapTo(HashSet()) { it.key }
    stepHome.values.removeAll { it !in left }
    newTurn(null, start = -1)
    lastFooterKey = null
    return gone
}

/** 分段载入时那一句在前面接上的段里（[Transcript.older]）：从它起截掉前面的段的后半截，最近的那一段整个去掉。 */
private fun Transcript.dropOlderFrom(key: String): List<ChatItem> {
    val at = older.indexOfFirst { it.key == key }
    if (at < 0) return emptyList()
    closeLive()
    val tail = older.subList(at, older.size)
    val gone = ArrayList<ChatItem>(tail.size + items.size)
    gone.addAll(tail)
    gone.addAll(items)
    tail.clear()
    items.clear()
    stepHome.clear()
    newTurn(null, start = -1)
    lastFooterKey = null
    return gone
}
