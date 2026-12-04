package io.github.miyu_agent.litemiyu.engine

/**
 * `/loop` 那一行（docs/01 第二十节第二小节，规矩照核心 `schedule/parse.rs`）：应用只认得出「停」的那一种（`off`、`stop`、`clear`，
 * 大小写不论）。停的那一句不开一轮：照 `/compact` 的办法不画你的那句话；别的（开循环）照终端画成你说的话（终端 agents.md「你敲的
 * `/loop` 那一行会原样显示在正文里」），读不懂的等核心的回执再收掉（[Transcript.loopReceipt]）。
 */
object LoopWords {
    fun isLoop(said: String): Boolean {
        val t = said.trim()
        return t == "/loop" || t.startsWith("/loop ") || t.startsWith("/loop\n") || t.startsWith("/loop\t")
    }

    fun isOff(said: String): Boolean {
        if (!isLoop(said)) return false
        val rest = said.trim().removePrefix("/loop").trim()
        return rest.lowercase() in OFF
    }

    /** 停掉循环的那一句（「停止循环」发的就是它，同终端 `/loop off`）。 */
    const val OFF_LINE = "/loop off"

    private val OFF = setOf("off", "stop", "clear")
}
