package io.github.miyu_agent.litemiyu.engine

// [Transcript] 里分段载入的那几样（文件超过 400 行拆出来的，EnginePages.kt 用）：一段开头怎么定 key、前面接上一段。

/** 这一份是分段载入的一段，第一条带的轮号是 [firstTag]：开头的行用 -[firstTag] 当 turn（见 [coreKeys]）。只在还空着时调。 */
internal fun Transcript.startPage(firstTag: Long) {
    coreKeys = true
    turn = -firstTag.toInt()
    pageStart = turn
}

/** 更早的一段（重放好的行，旧的在前）接在最前面。 */
internal fun Transcript.prepend(rows: List<ChatItem>) {
    older.addAll(0, rows)
}

/** 还没有开过一轮（会话开头、一段开头的第一轮以前）：这时来的一轮的用量不加脚注（[turnUsage]）。 */
internal val Transcript.beforeFirstTurn: Boolean get() = turn == pageStart
