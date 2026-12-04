package io.github.miyu_agent.litemiyu.engine

/*
 * 子代理的对话（docs/01 第十五节）：切进去时先照重放画完，之后它又开的每一轮照现场画（[Transcript.liveTurns] 为真：重放形状的那一句
 * 来了照这一刻开一轮，时间线展开、有用时）。切进去那一刻正在跑的那一轮从现在起算「在跑」（[resumeRunning]），收尾行不写用时（不知道它
 * 什么时候开始的，[Transcript.untimed]）。
 */

/** 切进去那一刻它这一轮在跑：这一轮的时间线照在跑的画（展开），之后来的步骤接在里面。 */
internal fun Transcript.resumeRunning(now: Long) {
    if (turn == 0) newTurn(null)
    turnStartedAt = now
    untimed = true
    for (k in turnStart until items.size) {
        val row = items[k]
        if (row is ChatItem.Steps && !row.turnRunning) items[k] = row.copy(turnRunning = true)
    }
}
