package io.github.miyu_agent.litemiyu.engine

import org.json.JSONObject

/**
 * 运行状态行的词库（docs/02 第八节第 5 条）：`res/raw/pulse.json`，原样拷自核心 litemiyu2 `resources/tui/pulse.json`（提交 42127e6），
 * 每个 `zh` 旁边的 `zh-Hant` 是 tools/gen-zh-hant.sh 照简体生成的（docs/04-多语言.md）。
 * 范围都是 `[最小, 最大]` 毫秒，每换上一个词在里面随机定一次。
 */
data class PulseWords(
    /** 一个词至少停多久：一阵事件完了，没停够也要等停够再换。 */
    val dwellMs: LongArray,
    /** 最后一件事之后安静多久，这一阵才算完。 */
    val quietMs: Long,
    /** 没有事件时，一个词待多久换。 */
    val idleMs: LongArray,
    /** 各档：这一轮跑了 `after` 秒以后用这些词，照 `after` 从小到大。 */
    val tiers: List<Pair<Long, List<String>>>,
) {
    /** 这一轮跑了 [ranMs] 该用哪一档的词：`after` 不超过它的最后一档；都超过的用第一档。 */
    fun pool(ranMs: Long): List<String> {
        val secs = ranMs / 1000
        return (tiers.lastOrNull { it.first <= secs } ?: tiers.firstOrNull())?.second.orEmpty()
    }

    override fun equals(other: Any?): Boolean = other is PulseWords && dwellMs.contentEquals(other.dwellMs) &&
        quietMs == other.quietMs && idleMs.contentEquals(other.idleMs) && tiers == other.tiers

    override fun hashCode(): Int = tiers.hashCode()

    companion object {
        /** 照 [lang]（`zh`、`en`）挑每一档的那一组词；没有这种语言的用英文。 */
        fun parse(json: String, lang: String): PulseWords {
            val o = JSONObject(json)
            fun range(key: String): LongArray {
                val a = o.getJSONArray(key)
                return longArrayOf(a.getLong(0), a.getLong(1))
            }
            val tiers = o.getJSONArray("tiers")
            val list = (0 until tiers.length()).map { k ->
                val t = tiers.getJSONObject(k)
                val all = t.getJSONObject("words")
                val words = all.optJSONArray(lang) ?: all.getJSONArray("en")
                t.getLong("after") to (0 until words.length()).map { words.getString(it) }
            }.sortedBy { it.first }
            return PulseWords(range("dwell_ms"), o.getLong("quiet_ms"), range("idle_ms"), list)
        }
    }
}

/**
 * 运行状态行这一刻写哪个词（照核心 lm2-ui `pulse.rs`）：按这一轮跑了多久分档；事件（新的一步、一步做完、开始写回答）来得快，一串
 * 算一阵，安静下来这一阵才算完，完了换一个词；一个词至少停一会儿（随机），没停够等停够；没有事件时待久了也换（随机）。不连着重复刚才
 * 那个，新的一轮从头挑。时间都是调用的一方给的毫秒数（测试里用虚拟时间），随机数照 [seed]（测试里固定）。
 */
class Pulse(seed: Long) {
    private var turn: Long? = null
    var word: String = ""
        private set

    /** 这个词什么时候换上的：流光照它从头扫。 */
    var shown: Long? = null
        private set
    private var dwell = 0L
    private var idle = 0L
    private var beat = 0
    private var lastEvent: Long? = null
    private var due = false
    private var seed = seed or 1L

    /**
     * [turn] 认是不是新的一轮（这一轮开始的时刻），[ranMs] 是这一轮跑了多久（等人回答的不算，照它分档），[beat] 是这一轮
     * 到现在出过几件事（只比变没变），[now] 是现在。
     */
    fun wordAfter(turn: Long, ranMs: Long, beat: Int, now: Long, words: PulseWords): String {
        if (this.turn != turn) {
            this.turn = turn
            word = ""
            this.beat = beat
            lastEvent = null
            due = false
        }
        if (beat != this.beat) {
            this.beat = beat
            lastEvent = now
        }
        // 最后一件事之后安静够了：这一阵完了，记一笔该换了。
        val last = lastEvent
        if (last != null && now - last >= words.quietMs) {
            lastEvent = null
            due = true
        }
        val pool = words.pool(ranMs)
        val held = shown?.let { now - it } ?: Long.MAX_VALUE
        val settled = held >= dwell
        val change = word.isEmpty() || (settled && (due || word !in pool)) || held >= idle
        if (change) {
            pick(pool)
            shown = now
            due = false
            dwell = between(words.dwellMs)
            idle = between(words.idleMs)
        }
        return word
    }

    /** 在 [pool] 里随机挑一个，不挑刚才那个（只有一个词的除外）。 */
    private fun pick(pool: List<String>) {
        val others = pool.filter { it != word }
        val choices = others.ifEmpty { pool }
        if (choices.isEmpty()) return
        word = choices[java.lang.Long.remainderUnsigned(next(), choices.size.toLong()).toInt()]
    }

    /** `[最小, 最大]` 毫秒里随机一个时长。 */
    private fun between(r: LongArray): Long {
        val span = maxOf(0L, r[1] - r[0]) + 1
        return minOf(r[0], r[1]) + java.lang.Long.remainderUnsigned(next(), span)
    }

    /** xorshift（同核心）：够用，不为这个引随机数库。 */
    private fun next(): Long {
        seed = seed xor (seed shl 13)
        seed = seed xor (seed ushr 7)
        seed = seed xor (seed shl 17)
        return seed
    }

    companion object {
        /**
         * 这一轮出过几件事（照 miyu-web `entriesBeat` 的意思：只算步与步的交界）：对话里多了一行（新的一段、回答的新一块……）、
         * 一步做完。接着往一条里写字不算，不然写回答时一直算在来事、词永远换不了。
         */
        fun beatOf(items: List<ChatItem>): Int {
            var n = items.size
            for (it in items) if (it is ChatItem.Steps) n += it.steps.size + it.steps.count { s -> s.endedAt != null }
            return n
        }
    }
}
