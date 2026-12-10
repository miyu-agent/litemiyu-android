package io.github.miyu_agent.litemiyu.engine

/**
 * 长列表上面的搜索框：边打字边筛，筛法是终端的模糊搜索（[Fuzzy]，lm2-ui `fuzzy.rs`：不分大小写、字照先后出现不必挨着、空格拆段、
 * 标点不算、切截匹配、词头和挨着加分）。终端各处怎么用它，这里照着分两种：
 * - [filter]：筛并排（越像越前，同分照原来的先后）：换模型的面板（`app/model_list.rs`）、添加供应商的目录（`settings/models/catalog.rs`、
 *   首次设置 `opening/more.rs`）、首次设置选模型（`opening/model.rs`）、会话列表（`session_list.rs`）。
 * - [keep]：只筛、照原来的先后（终端设置页供应商和模型两栏、选默认模型的 `hit`，`settings/models/nav.rs`、`pick.rs`）。
 * 不碰界面，JVM 测试守着（`SearchTest`、`FuzzyTest`）。
 */
object Search {
    /**
     * 列表多于这么多项时才显示搜索框（docs/02 第七节第 9 条）。终端什么列表都能直接打字筛、打了才出那一行搜索的字，没有空着的框；
     * 手机上打字要先有框，短的列表一眼看得完，不放一个空框（自己定的，同原来）。
     */
    const val THRESHOLD = 8

    /** 要不要显示搜索框。 */
    fun shown(count: Int): Boolean = count > THRESHOLD

    /** 筛并排 [items]：[names] 给出一项用来比对的几个字段（例如模型的显示名和编号），每一段取最对得上的那个字段。 */
    fun <T> filter(items: List<T>, query: String, names: (T) -> List<String>): List<T> = Fuzzy.rank(query, items, names)

    /** 只筛、不改先后。 */
    fun <T> keep(items: List<T>, query: String, names: (T) -> List<String>): List<T> = Fuzzy.keep(query, items, names)

    /**
     * [query] 在 [text] 里对上的字，换成 UTF-16 的区间（挨着的并成一段，从前到后）：列表里把它们换成强调色加粗（终端 `ui/rows.rs` 的
     * `marked`）。没在搜、没对上的是空的。表情这类占两格的字整个字算进去。
     */
    fun marks(query: String, text: String): List<IntRange> {
        if (query.isBlank() || text.isEmpty()) return emptyList()
        val out = ArrayList<IntRange>()
        for (cp in Fuzzy.marks(query, text)) {
            val from = Fuzzy.utf16(text, cp)
            val to = Fuzzy.utf16(text, cp + 1) - 1
            val last = out.lastOrNull()
            if (last != null && last.last + 1 == from) out[out.size - 1] = last.first..to else out += from..to
        }
        return out
    }

    /**
     * 列表头上的数（「模型  37」「303 个模型」）：在筛的时候写对上的几个，同终端 `/model` 框上边框的 `{count}` 数的是筛出来的
     * （`ui/model_list.rs`：`list.matches()`）；不在筛的写全部。
     */
    fun count(total: Int, shown: Int, query: String): Int = if (query.isBlank()) total else shown
}
