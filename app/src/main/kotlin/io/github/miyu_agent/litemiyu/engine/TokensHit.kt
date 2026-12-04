package io.github.miyu_agent.litemiyu.engine

/**
 * 核心写好的用量的一段拆成 token 数和缓存命中率：会话的累计「Σ29.7k(C80%)」（终端 `usage_cell.total`），一轮的「13.9k(C68%)」（终端
 * `done_row`）。数和命中率照旧是核心算、核心写的，应用只把「C68%」换成带文字的写法（docs/02 第二十节：「缓存命中 68%」）。
 * 不带「Σ」也不带「(C…%)」的（时刻、模型、花费、速度）不是这一种，交回 null。
 */
data class TokensHit(val tokens: String, val hit: String?, val sum: Boolean) {
    companion object {
        private val RE = Regex("""^(Σ)?([^\s()Σ]+)(?:\(C([0-9]+(?:\.[0-9]+)?)%\))?$""")

        fun parse(part: String): TokensHit? {
            val m = RE.matchEntire(part.trim()) ?: return null
            val sum = m.groupValues[1].isNotEmpty()
            val hit = m.groupValues[3].ifEmpty { null }
            if (!sum && hit == null) return null
            return TokensHit(m.groupValues[2], hit, sum)
        }
    }
}
