package io.github.miyu_agent.litemiyu.engine

/**
 * 运行状态行一轮要记的：换词的 [Pulse]、等人回答的那几段（不算用时）。
 */
class PulseTurn(seed: Long) {
    val pulse = Pulse(seed)

    /** 等人回答的那几段一共多久（等完了的）。 */
    var waited = 0L

    /** 正在等人回答的那一段从什么时候开始；没在等是 null。 */
    var waitingSince: Long? = null

    /** 开始等（已经在等的不改开始的时刻）。 */
    fun startWaiting(now: Long) {
        if (waitingSince == null) waitingSince = now
    }

    /** 等完了：这一段算进 [waited]。 */
    fun stopWaiting(now: Long) {
        waitingSince?.let { waited += now - it }
        waitingSince = null
    }
}

/**
 * 照这一轮开始的时刻（Engine 记的 `turnStartedAt`）留着每一轮的 [PulseTurn]：切到别的会话再切回来、页面重建以后运行状态行重新组合，
 * 接着用同一份，词不换成别的、等人的那几段照旧不算用时（帮手一百 2026-12-06 实测：原来每次切回来都新起一个 [Pulse]，「Thinking」
 * 切回来成了「Mulling」，等过的时间也忘了）。只留最近用过的 [keep] 轮。
 */
class PulseTurns(private val keep: Int = KEEP) {
    private val turns = LinkedHashMap<Long, PulseTurn>(keep + 1, 0.75f, true)

    @Synchronized
    fun of(start: Long, seed: () -> Long): PulseTurn {
        val turn = turns.getOrPut(start) { PulseTurn(seed()) }
        while (turns.size > keep) turns.remove(turns.keys.first())
        return turn
    }

    companion object {
        const val KEEP = 16

        /** 整个应用共用的一份（同 [Pulse] 的词库一样跟着进程走）。 */
        val shared = PulseTurns()
    }
}
