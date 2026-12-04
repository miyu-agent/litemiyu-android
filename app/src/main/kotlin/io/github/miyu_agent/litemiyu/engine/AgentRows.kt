package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.acp.Job
import io.github.miyu_agent.litemiyu.acp.JobKind
import io.github.miyu_agent.litemiyu.acp.JobList

/**
 * 子代理的状态行列哪几个、窗口画哪一段（纯函数，docs/02 第二十一节）。照终端 `lm2-ui`：
 * - 列哪几个（`jobs.rs` 的 `listed`）：在跑的子代理，加上正在看的那一个（做完了也留着，写它怎么结束的）；做完、没在看的当场不列。
 * - 窗口（`ui/agents/window.rs`）：多于 [MOST] 个（`layout.json` 的 `agent_rows`）时只画一段，「主会话」那一行钉在最上面；只有下面没画的时
 *   画满 [MOST] 个、下面写「还有 N 个」，滚到最底画满、上面写「上面还有 N 个」，在中间两行提示都写、少画一个。点提示往那边翻一页。
 */
object AgentRows {
    /** 终端 `layout.agent_rows`。 */
    const val MOST = 5

    /** 状态行上的一个子代理。[viewing] 是正在看它。 */
    data class Row(val job: Job, val viewing: Boolean)

    fun listed(list: JobList, viewing: String?): List<Row> =
        list.jobs.filter { it.kind == JobKind.AGENT && (it.running || it.job == viewing) }.map { Row(it, it.job == viewing) }

    /** 画第 [start]～[end]（不含）个；[above] 是写不写「上面还有 [start] 个」，[below] 是「还有 N 个」的 N。 */
    data class Window(val start: Int, val end: Int, val above: Boolean, val below: Int)

    /** 从第 [start] 个画起（超了的限到最后一屏），[most] 是最多画几个。 */
    fun window(total: Int, start: Int, most: Int = MOST): Window {
        if (total <= most) return Window(0, total, false, 0)
        if (most <= 0) return Window(0, 0, false, total)
        val s = start.coerceIn(0, total - most)
        val (above, shown) = when {
            s == 0 || s == total - most -> (s > 0) to most
            most >= 2 -> true to most - 1
            else -> false to 1
        }
        return Window(s, s + shown, above, total - s - shown)
    }

    /** 要摆进窗口里的第 [aim] 个（正在看的那一个）不在 [w] 里：从让它看得见的地方画起；在里面的照旧。 */
    fun reveal(total: Int, start: Int, aim: Int?, most: Int = MOST): Window {
        val w = window(total, start, most)
        if (aim == null || aim in w.start until w.end) return w
        // 往上翻：它在最上面（上面有提示行时它在第二行，从它往前一个起画）；往下翻：它在最下面
        val from = if (aim < w.start) aim else aim - most + 1
        val tried = window(total, from, most)
        if (aim in tried.start until tried.end) return tried
        return window(total, if (aim < w.start) aim - 1 else aim - most + 2, most)
    }

    /** 点「上面还有 N 个」「还有 N 个」：往那边翻一页（终端点提示行）。 */
    fun page(total: Int, start: Int, down: Boolean, most: Int = MOST): Int {
        val w = window(total, start, most)
        val step = maxOf(1, w.end - w.start)
        return (if (down) start + step else start - step).coerceIn(0, maxOf(0, total - most))
    }

    /**
     * 右边那一格：token（0 的不写，终端）和用时。在跑的照开始的时刻走到 [now]，结束的照核心算好的一共多久。
     * [short] 是 token 的短写法（1.2k），[clock] 是用时的写法（12s、3m 05s）。
     */
    fun stats(job: Job, now: Long, short: (Long) -> String, clock: (Long) -> String): String {
        val ms = when {
            job.running && job.startedAt != null -> now - job.startedAt
            job.tookMs != null -> job.tookMs
            job.startedAt != null && job.endedAt != null -> job.endedAt - job.startedAt
            else -> 0
        }
        val t = clock(ms)
        return if (job.tokens > 0) "${short(job.tokens)} · $t" else t
    }
}
