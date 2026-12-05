package io.github.miyu_agent.litemiyu.ui.chat

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember

/**
 * 输入框上面那一叠里一行一行列着的东西（排着的话、子代理的行、提示条）：哪几行画着、哪几行在出来、哪几行在收（docs/02 第十一节第 20 条）。
 * 一行没了不当场拿掉：照它最后的样子留在原来的位置，由它自己的 [Unfold] 收回 0 以后才拿掉（[DockRows.gone]）；新来的一行从 0 长出来。
 * 这样这一叠的总高度怎么变都是一行一行的同一种过渡，不出「一帧变完」。不碰 Compose 的部分在 [DockRows.merge]，JVM 测试守着。
 */
@Stable
internal class DockRows<T> {
    /** 一行：[visible] 为假的是在收的（它已经不在列表里了）；[enter] 为真的是这一叠画出来以后才来的，从 0 长出来。 */
    data class Row<T>(val key: Any, val item: T, val visible: Boolean, val enter: Boolean)

    private var rows: List<Row<T>> = emptyList()
    private var first = true
    private val ticks = mutableIntStateOf(0)

    /** 照现在的列表 [now] 排出要画的几行（在组合里调；收完拿掉一行时 [gone] 让它重排）。 */
    fun update(now: List<T>, key: (T) -> Any): List<Row<T>> {
        ticks.intValue
        rows = merge(rows, now, key, enter = !first)
        first = false
        return rows
    }

    /** 在收的那一行 [key] 收完了，拿掉。 */
    fun gone(key: Any) {
        val left = rows.filterNot { it.key == key && !it.visible }
        if (left.size != rows.size) {
            rows = left
            ticks.intValue++
        }
    }

    companion object {
        /**
         * 上一次画的几行 [prev] 和现在的列表 [now] 合起来：[now] 里的照 [now] 的先后、都画着；[prev] 里有、[now] 里没有的留在原来的
         * 位置（跟在它原来前面那一行后面）、标成在收。[now] 里新来的、[enter] 为真时标成要长出来（第一次排的不长：这一叠出来时整叠一起出来）。
         * 收着的那一行又回到 [now] 里的，照画着的算（它的 [Unfold] 从当时的高度接着长回去）。
         */
        fun <T> merge(prev: List<Row<T>>, now: List<T>, key: (T) -> Any, enter: Boolean): List<Row<T>> {
            val nowKeys = now.mapTo(HashSet(), key)
            val prevAt = HashMap<Any, Int>().apply { prev.forEachIndexed { i, r -> put(r.key, i) } }
            val out = ArrayList<Row<T>>(now.size + prev.size)
            var p = 0
            fun flushTo(end: Int) {
                while (p < end) {
                    val r = prev[p++]
                    if (r.key !in nowKeys) out += r.copy(visible = false, enter = false)
                }
            }
            for (item in now) {
                val k = key(item)
                val at = prevAt[k]
                if (at != null && at >= p) {
                    flushTo(at)
                    p = at + 1
                }
                out += Row(k, item, visible = true, enter = at == null && enter)
            }
            flushTo(prev.size)
            return out
        }
    }
}

/** 在组合里记着的 [DockRows]（换了会话外面的 key 换，跟着重来）。 */
@Composable
internal fun <T> rememberDockRows(): DockRows<T> = remember { DockRows() }
