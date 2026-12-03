package io.github.miyu_agent.litemiyu.engine

/**
 * 哪一句能编辑、哪一轮能重做（docs/02 第十二节，照 miyu-web `said.js`：重做只有最新的一轮有；编辑照派工单每一句都有）。纯函数，测试用。
 * 只有核心给了轮号的才能撤（[ChatItem.User.turn]）；核心自己开的一轮（[ChatItem.Woke]）撤不了，它前面的也够不着（docs/01「撤回一轮」）。
 */
object TurnRules {
    /** 能编辑的那几句的 key：有轮号、后面没有核心自己开的一轮。 */
    fun editable(items: List<ChatItem>): Set<String> {
        val woke = items.indexOfLast { it is ChatItem.Woke }
        val out = HashSet<String>()
        for (k in woke + 1 until items.size) {
            val u = items[k] as? ChatItem.User ?: continue
            if (u.turn != null) out += u.key
        }
        return out
    }

    /** 带「重做」的那一行脚注：最后一轮是你说的话开的、有轮号、已经结束了（有脚注）。没有的是 null。 */
    fun redoFooter(items: List<ChatItem>): String? {
        val user = items.indexOfLast { it is ChatItem.User }
        if (user < 0 || (items[user] as ChatItem.User).turn == null) return null
        if (items.indexOfLast { it is ChatItem.Woke } > user) return null
        return (items.lastOrNull { it is ChatItem.Footer } as? ChatItem.Footer)?.key?.takeIf { key ->
            items.indexOfFirst { it.key == key } > user
        }
    }
}
