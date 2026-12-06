package io.github.miyu_agent.litemiyu.markdown.code

/**
 * 代码里一段字是哪一种（终端 `theme::code_*` 那 11 种，加上 diff 的加、删两种）。没认出来的不记（照原色）。
 * 用小整数，不用枚举：一段一段攒进 [Spans] 的 IntArray 里。
 */
object Tok {
    const val KEYWORD = 0
    const val FUNCTION = 1
    const val STRING = 2
    const val NUMBER = 3
    const val COMMENT = 4
    const val TYPE = 5
    const val CONSTANT = 6
    const val PROPERTY = 7
    const val OPERATOR = 8
    const val MACRO = 9
    const val PARAMETER = 10
    const val ADDED = 11
    const val REMOVED = 12

    /** 有几种（界面按它建颜色的表）。 */
    const val COUNT = 13

    /** 不上色（只在分词时用，不记进 [Spans]）。 */
    const val PLAIN = -1
}

/**
 * 着好色的几段：每段三个整数（从、到（不含）、[Tok] 的哪一种），下标是 UTF-16 的位置。挨着的同一种接成一段；[Tok.PLAIN] 不记。
 */
class Spans(capacity: Int = 24) {
    var data = IntArray(capacity * 3)
        private set

    /** 用了 [data] 的前多少个整数（段数的三倍）。 */
    var size = 0
        private set

    val count: Int get() = size / 3

    fun start(k: Int) = data[k * 3]
    fun end(k: Int) = data[k * 3 + 1]
    fun kind(k: Int) = data[k * 3 + 2]

    fun add(start: Int, end: Int, kind: Int) {
        if (end <= start || kind == Tok.PLAIN) return
        if (size >= 3 && data[size - 1] == kind && data[size - 2] == start) {
            data[size - 2] = end
            return
        }
        if (size + 3 > data.size) data = data.copyOf(maxOf(data.size * 2, 24))
        data[size] = start
        data[size + 1] = end
        data[size + 2] = kind
        size += 3
    }

    /** 清空（重复用同一份当草稿）。 */
    fun clear() {
        size = 0
    }
}
