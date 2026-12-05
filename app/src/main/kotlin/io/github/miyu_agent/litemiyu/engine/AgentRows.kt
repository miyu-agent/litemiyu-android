package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.acp.Job
import io.github.miyu_agent.litemiyu.acp.JobKind
import io.github.miyu_agent.litemiyu.acp.JobList

/**
 * 子代理的状态行列哪几个、画哪几个（纯函数，docs/02 第二十一节）。照终端 `lm2-ui`：
 * - 列哪几个（`jobs.rs` 的 `listed`）：在跑的子代理，加上正在看的那一个（做完了也留着，写它怎么结束的），照开始的先后；做完、没在看的当场不列。
 * - 画哪几个（项目主人 2026-12-06：「子代理状态行修改为最多显示 2 行，如果超过 2 个，点击还有 x 个的时候会打开右侧边栏」）：最多 [MOST] 个，
 *   照终端的窗口（`ui/agents/window.rs`）从头画起、留最前面的；正在看的那一个总画着（终端「要摆进窗口里的」），不在前 [MOST] 个里的顶掉最后一个。
 *   没画的写「还有 N 个」（终端的字），点了开右侧边栏的「后台任务」卡（不再像终端那样翻页，所以也没有「上面还有 N 个」）。
 */
object AgentRows {
    /** 最多画几个子代理（项目主人 2026-12-06；终端 `layout.agent_rows` 是 5）。「主会话」那一行不算在里面。 */
    const val MOST = 2

    /** 状态行上的一个子代理。[viewing] 是正在看它。 */
    data class Row(val job: Job, val viewing: Boolean)

    fun listed(list: JobList, viewing: String?): List<Row> =
        list.jobs.filter { it.kind == JobKind.AGENT && (it.running || it.job == viewing) }.map { Row(it, it.job == viewing) }

    /** 画的几个 [rows]（照列着的先后）和没画的有几个 [more]（写「还有 N 个」）。 */
    data class Shown(val rows: List<Row>, val more: Int)

    /** 列着的 [rows] 里画哪几个：前 [most] 个；正在看的不在里面的，前 [most] - 1 个加上它（照列着的先后）。 */
    fun shown(rows: List<Row>, most: Int = MOST): Shown {
        if (rows.size <= most) return Shown(rows, 0)
        if (most <= 0) return Shown(emptyList(), rows.size)
        val head = rows.subList(0, most)
        val viewed = rows.firstOrNull { it.viewing }
        val picked = if (viewed == null || viewed in head) head else head.subList(0, most - 1) + viewed
        return Shown(picked, rows.size - picked.size)
    }

    /**
     * 右边那一格：token（0 的不写，终端）和用时（[JobsView.elapsedMs]，右侧边栏「后台任务」卡里那一行的用时也照它）。
     * [short] 是 token 的短写法（1.2k），[clock] 是用时的写法（12s、3m 05s）。
     */
    fun stats(job: Job, now: Long, short: (Long) -> String, clock: (Long) -> String): String {
        val t = clock(JobsView.elapsedMs(job, now))
        return if (job.tokens > 0) "${short(job.tokens)} · $t" else t
    }
}
