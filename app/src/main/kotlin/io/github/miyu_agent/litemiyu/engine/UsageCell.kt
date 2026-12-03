package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.acp.ContextState
import io.github.miyu_agent.litemiyu.acp.Cost

/**
 * 输入框下面那一行右边那一格（docs/02 第七节第 3 条，照 miyu-web `footer.js` 的取舍）：一个小圆环（上下文占窗口多少）·
 * 核心写好的累计 token（缓存命中率）· 花费。数和字都是核心给的，这里只决定画什么、放不下时先收哪一段。
 *
 * - 圆环：没用过的不画；接近压缩线（离线不到 [WARN_MARGIN] 个百分点）换成警告色；正在压缩、超过窗口、压缩失败换成错误色，
 *   并写明是哪一种（[state]）。
 * - 核心不带用量明细（旧的核心）：圆环照 usage_update 的用了多少、窗口多大画，右边只有花费（第一版能拿到的数；是 0 的不写）。
 */
data class UsageCell(
    val ring: Ring?,
    val state: ContextState?,
    /** 放得下时显示的几段，照先后排；[fits] 交回放不下时一次收一段以后的样子。 */
    val parts: List<String>,
    /** 旧的核心：usage_update 里的花费（界面照第一版的写法写）。 */
    val legacyCost: Cost?,
) {
    /** 圆环：占了多少（0～1，超过窗口的按 1 画）、什么颜色。 */
    data class Ring(val ratio: Float, val level: Level)

    enum class Level { NORMAL, WARN, ERROR }

    /**
     * 放不下时依次试的几种：先收花费，再收缓存命中率（累计那一段括号里的），累计 token 一直留着。卡住的写明是哪一种，
     * 那几个字最后才收（界面上它总在）。
     */
    fun fits(): List<List<String>> {
        if (parts.isEmpty()) return listOf(emptyList())
        val first = parts.first()
        val bare = first.replace(HIT, "")
        return listOf(parts, listOf(first), listOf(bare)).distinct()
    }

    val isEmpty: Boolean get() = ring == null && state == null && parts.isEmpty() && legacyCost == null

    companion object {
        /** 离压缩线还有几个百分点时换成警告色。 */
        const val WARN_MARGIN = 10

        private val HIT = Regex("""\s*\([^()]*\)\s*$""")

        fun of(s: OpenSession): UsageCell {
            val ext = s.sessionUsage
            val ctx = ext?.context
            val used = ctx?.used ?: s.usage?.used ?: 0L
            val window = ctx?.window ?: s.usage?.size
            val line = ctx?.compactionLine
            val state = ctx?.state
                ?: if (s.compacting) ContextState.COMPACTING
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
                Ring(ratio, level)
            }
            return UsageCell(ring, state, ext?.parts.orEmpty().filter { it.isNotBlank() }, if (ext == null) s.usage?.cost?.takeIf { it.amount > 0 } else null)
        }
    }
}
