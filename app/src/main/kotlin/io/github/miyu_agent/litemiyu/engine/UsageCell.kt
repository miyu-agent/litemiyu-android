package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.acp.ContextState
import io.github.miyu_agent.litemiyu.acp.Cost

/**
 * 输入框下面那一行（docs/02 第二十节）：一个小圆环（上下文占窗口多少）、累计 token、缓存命中率、花费。数和字都是核心给的
 * （累计、命中率从核心写好的「Σ29.7k(C80%)」拆出来，[TokensHit]；花费照核心写好的那一段），这里只决定画什么；放不下时先收哪一段在界面上
 * （`ui/chat/UsageFit.kt`）。
 *
 * - 圆环：没用过的不画；接近压缩线（离线不到 [WARN_MARGIN] 个百分点）换成警告色；正在压缩、超过窗口、压缩失败换成错误色，
 *   并写明是哪一种（[state]）。
 * - 核心不带用量明细（旧的核心）：圆环照 usage_update 的用了多少、窗口多大画，只有花费（第一版能拿到的数；是 0 的不写）。
 */
data class UsageCell(
    val ring: Ring?,
    val state: ContextState?,
    /** 累计 token（核心写好的，不带「Σ」）；还是 0 的核心不给，是 null。 */
    val total: String?,
    /** 缓存命中率（核心写好的数，不带「%」）。 */
    val hit: String?,
    /** 花费那几段（核心写好的「$0.00212」；认不出的段也放在这里，照原样显示、和花费一起先省）。 */
    val spent: List<String>,
    /** 旧的核心：usage_update 里的花费（界面照第一版的写法写）。 */
    val legacyCost: Cost?,
) {
    /** 圆环：占了多少（0～1，超过窗口的按 1 画）、什么颜色；[used]、[window] 给无障碍的说明写几成。 */
    data class Ring(val ratio: Float, val level: Level, val used: Long = 0, val window: Long = 0)

    enum class Level { NORMAL, WARN, ERROR }

    val isEmpty: Boolean get() = ring == null && state == null && total == null && spent.isEmpty() && legacyCost == null

    companion object {
        /** 离压缩线还有几个百分点时换成警告色。 */
        const val WARN_MARGIN = 10

        fun of(s: OpenSession): UsageCell {
            val ext = s.sessionUsage
            val ctx = ext?.context
            val used = ctx?.used ?: s.usage?.used ?: 0L
            val window = ctx?.window ?: s.usage?.size
            val line = ctx?.compactionLine
            val state = ctx?.state
                ?: if (s.compacting != null) ContextState.COMPACTING
                else if (window != null && window > 0 && used > window) ContextState.OVER
                else null
            // 没用过的、不知道窗口多大的（docs/02 第八节第 4 条：核心不知道模型的窗口时照样发 token 的明细）：圆环不画，别的照显示
            val ring = if (used <= 0 || window == null || window <= 0) {
                null
            } else {
                val ratio = (used.toDouble() / window).coerceIn(0.0, 1.0).toFloat()
                val level = when {
                    state != null -> Level.ERROR
                    line != null && used * 100.0 / window >= line - WARN_MARGIN -> Level.WARN
                    else -> Level.NORMAL
                }
                Ring(ratio, level, used, window)
            }
            var total: String? = null
            var hit: String? = null
            val spent = mutableListOf<String>()
            for (p in ext?.parts.orEmpty().filter { it.isNotBlank() }) {
                val t = TokensHit.parse(p)?.takeIf { it.sum && total == null }
                if (t != null) {
                    total = t.tokens
                    hit = t.hit
                } else {
                    spent += p.trim()
                }
            }
            return UsageCell(ring, state, total, hit, spent, if (ext == null) s.usage?.cost?.takeIf { it.amount > 0 } else null)
        }
    }
}
