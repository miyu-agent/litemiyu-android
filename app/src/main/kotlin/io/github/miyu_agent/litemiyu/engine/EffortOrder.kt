package io.github.miyu_agent.litemiyu.engine

/**
 * 思考程度那几档的先后（docs/02 第十二节第 7 条）：照 miyu-web `layout.json` 的 `effort_order`（关、默认、极低、低、中、高、更高、
 * 最高；只有开关的是 关、默认、开），认不出的名字照核心给的先后排在后面。[DEFAULT] 是核心「继承默认设置」那一项的值。
 */
object EffortOrder {
    const val DEFAULT = io.github.miyu_agent.litemiyu.acp.ConfigOption.EFFORT_DEFAULT
    private val ORDER = listOf("off", DEFAULT, "minimal", "low", "medium", "high", "xhigh", "max", "on")

    fun <T> sort(options: List<T>, value: (T) -> String): List<T> {
        val known = ORDER.mapNotNull { v -> options.firstOrNull { value(it) == v } }
        return known + options.filter { value(it) !in ORDER }
    }
}
