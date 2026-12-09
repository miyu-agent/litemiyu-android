package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.acp.TurnUsage

// [Transcript] 里一轮的用量放进哪一行脚注（文件超过 400 行拆出来的）。

/**
 * 核心交来一轮的用量（一轮结束时那条 usage_update 的 `turn`）。核心 42127e6 起它在 session/prompt 的回答之后到，归到刚拿到
 * 回答的那一轮：放进那一轮的脚注。排着队的下一轮可能已经开始了（B-6），所以先看刚结束的那一轮的脚注还空着没有。
 * 载入的历史没有脚注（没有用时），照核心给的这一行加一个；更早的核心在一轮结束以前就发，先记着。
 */
fun Transcript.turnUsage(usage: TurnUsage) {
    if (beforeFirstTurn || turn == slashDone) return
    val last = lastFooterKey
    lastFooterKey = null
    if (last != null) {
        val at = items.indexOfLast { it.key == last }
        val f = items.getOrNull(at) as? ChatItem.Footer
        if (f != null && f.usage == null) {
            items[at] = f.copy(usage = usage)
            return
        }
    }
    if (turnStartedAt != null) {
        earlyUsage = usage
        return
    }
    val key = "f$turn"
    val at = footerOfTurn()
    if (at >= 0) {
        items[at] = (items[at] as ChatItem.Footer).copy(usage = usage)
        return
    }
    closeLive()
    val outcome = usage.errorMessage?.let { TurnOutcome.Failed(it, usage.errorClass) } ?: TurnOutcome.Done // 出错的那一轮照现场画（AD-60）
    items.add(ChatItem.Footer(key, null, usage.model, null, outcome, usage, turnAnswer.toString()))
    footerTurn = turn
}

/**
 * 这一轮的脚注（key `f$turn`）在 [Transcript.items] 的哪一行，没有的是 -1：和 `items.indexOfLast { it.key == "f$turn" }` 一样。
 * 载入旧会话时每一轮的用量来的时候这一轮的脚注都还没加，原来每次把整份列表从尾扫到头（3000 轮的会话 3 万多行，一共扫几千万次）。
 * 脚注只在两处加（[Transcript.finishTurn]、[turnUsage]），加的时候 key 是当时的轮号；轮号只往上加，[Transcript.clear] 清空列表时才归零。
 * 所以这一轮还没加过脚注（[Transcript.footerTurn] 不是这一轮）时列表里不会有这一轮的 key，不用找；加过的照原来从尾往前找（就在末尾附近）。
 */
internal fun Transcript.footerOfTurn(): Int {
    if (footerTurn != turn) return -1
    val key = "f$turn"
    return items.indexOfLast { it.key == key }
}
