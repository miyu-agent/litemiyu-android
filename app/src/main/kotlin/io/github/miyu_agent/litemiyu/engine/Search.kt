package io.github.miyu_agent.litemiyu.engine

import java.util.Locale

/**
 * 长列表上面的搜索（docs/02 第七节第 9 条）：边打字边筛。输入按空白拆成几个词，每个词都要出现在名字里（次序不限），不分大小写；
 * 空的输入什么都不筛。不碰界面，JVM 测试守着。
 */
object Search {
    /** 列表多于这么多项时才显示搜索框。 */
    const val THRESHOLD = 8

    /** 要不要显示搜索框。 */
    fun shown(count: Int): Boolean = count > THRESHOLD

    /** 输入拆成的词（小写）。 */
    fun words(query: String): List<String> =
        query.trim().split(WHITESPACE).filter { it.isNotEmpty() }.map { it.lowercase(Locale.ROOT) }

    /** [text] 里每个词都有。 */
    fun matches(text: String, words: List<String>): Boolean {
        if (words.isEmpty()) return true
        val t = text.lowercase(Locale.ROOT)
        return words.all { t.contains(it) }
    }

    /** 筛 [items]：[names] 给出一项用来比对的名字（可以几个，例如模型的显示名和编号，任何一个整体对上都算）。 */
    fun <T> filter(items: List<T>, query: String, names: (T) -> List<String>): List<T> {
        val w = words(query)
        if (w.isEmpty()) return items
        return items.filter { item -> names(item).any { matches(it, w) } }
    }

    private val WHITESPACE = Regex("\\s+")
}
