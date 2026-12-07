package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.acp.Job
import io.github.miyu_agent.litemiyu.acp.JobIds
import io.github.miyu_agent.litemiyu.acp.JobKind
import io.github.miyu_agent.litemiyu.acp.JobList

/**
 * 子代理的状态行列哪几个、画哪几个（纯函数，docs/02 第二十一节）。照终端 `lm2-ui`（主线 0e7bfe9，TR-2）：
 * - 列哪几个、什么次序（`jobs/tree.rs` 的 `tree`）：子代理照 `parent` 挂成树（核心 `jobs = 2` 起孙辈也在列表里）。主会话直接派的那一层总列着；
 *   往下只展开从主会话到正在看的那一个这一路：路上的各辈、正在看的那个，它们的孩子列在底下；不在这一路上的收着，不列孩子，名字后面写「（+N）」
 *   （[Row.folded]：它直接派的、还在跑的子代理有几个）。停在主会话时就只有一层。深度优先压平成一列，同一层照开始的先后（编号一段一段的数）。
 *   列的：在跑的；正在看的那个和它往上的各辈（做完了也留着，写它怎么结束的）；下面还有在跑的的。后台命令不进这棵树（终端同样）。旧的核心没有
 *   `parent`，就是一层，也没有「（+N）」。
 * - 画哪几个（项目主人 2026-12-06：「子代理状态行修改为最多显示 2 行，如果超过 2 个，点击还有 x 个的时候会打开右侧边栏」）：最多 [MOST] 行，照树的先后
 *   取最前面的；切进某个子代理时，从主会话到它这一路上的各辈（连它自己）一定都画（它们是「现在在哪」的路标，可以超过 [MOST] 行），别的只在还有余量时
 *   照树的先后补上（派工单定）。没画出来的、在跑的写「还有 N 个」（终端的字），点了开右侧边栏的「后台任务」卡（不翻页，所以也没有「上面还有 N 个」）。
 * - 连线（`ui/agents.rs` 的 `branch_lead`）：[Row.depth] 第几层（主会话派的是 1），[Row.guides] 从第 2 层到父亲那一层每一个祖先后面还有没有弟弟
 *   （有的那一列往下画 `│`），[Row.last] 是父亲列着的孩子里最后一个（`└`，不是的 `├`）。[listed] 里连线照列着的整列算；[shown] 定了画哪几行以后，连线照画出来的几行重算（没画出来的弟弟不算，连线只画到最后一个看得见的孩子）。
 */
object AgentRows {
    /** 最多画几个子代理（项目主人 2026-12-06；终端 `layout.agent_rows` 是 5）。「主会话」那一行不算在里面。 */
    const val MOST = 2

    /** 缩进最多几层（终端 `indent_cap`：窗口每 12 列给一层，至少 1 层、至多 3 层）。 */
    const val INDENT_MAX = 3

    /** 终端一层缩进是几列（`indent_cap` 的 12）。 */
    private const val COLUMNS_PER_LEVEL = 12

    /** 防着列表里出了环（孩子又是祖先的）一直往下走：再深的不列（终端 `DEEPEST`）。 */
    private const val DEEPEST = 64

    /**
     * 状态行上的一个子代理。[viewing] 是正在看它；[onPath] 是它在主会话到正在看的那一个这一路上（连正在看的那个）；[depth]、[guides]、[last] 是树的
     * 连线（见上）；[folded] 是收着时名字后面「（+N）」的 N，展开的、没有在跑的孩子的是 0。
     */
    data class Row(
        val job: Job,
        val viewing: Boolean,
        val depth: Int = 1,
        val guides: List<Boolean> = emptyList(),
        val last: Boolean = true,
        val folded: Int = 0,
        val onPath: Boolean = viewing,
        /** 上一级的任务编号（主会话派的是 null；上一级不在列表里的也当成 null，同 [listed] 挂树的算法）。[shown] 照它重算连线。 */
        val parentKey: String? = null,
    )

    /** 照树压平的一列（终端 `Jobs::tree`）。[viewing] 是正在看的子代理的任务编号。 */
    fun listed(list: JobList, viewing: String?): List<Row> {
        val agents = list.jobs.filter { it.kind == JobKind.AGENT }
        val byId = agents.associateBy { it.job }
        // 正在看的那个和它往上的各辈
        val path = HashSet<String>()
        var at = viewing?.let(byId::get)
        while (at != null && path.size <= DEEPEST && path.add(at.job)) at = at.parent?.let(byId::get)
        // 上一级不在列表里的（旧的核心、上一级已经被核心挤出列表）当成主会话派的
        val kids = agents.groupBy { a -> a.parent?.takeIf { it in byId && it != a.job } }
            .mapValues { (_, v) -> v.sortedWith { a, b -> JobIds.compare(a.job, b.job) } }
        // 在跑的、下面还有在跑的（终端 `kept` 不带路的那一种，数「（+N）」用）
        val liveMemo = HashMap<String, Boolean>()
        fun live(job: Job, depth: Int): Boolean = liveMemo.getOrPut(job.job) {
            job.running || depth < DEEPEST && kids[job.job].orEmpty().any { live(it, depth + 1) }
        }
        fun kept(job: Job, depth: Int): Boolean = job.job in path || live(job, depth)
        val out = ArrayList<Row>()
        fun grow(parent: String?, depth: Int, guides: List<Boolean>) {
            if (depth > DEEPEST) return
            val shown = kids[parent].orEmpty().filter { kept(it, depth) }
            shown.forEachIndexed { i, job ->
                val last = i == shown.lastIndex
                val open = job.job in path
                val folded = if (open) 0 else kids[job.job].orEmpty().count { live(it, depth + 1) }
                out += Row(job, job.job == viewing, depth, guides, last, folded, open, parent)
                // 收着的不往下列（TR-2）；第 1 层前面没有线：它的孩子从第 2 层起才记要不要往下画 `│`
                if (open) grow(job.job, depth + 1, if (depth > 1) guides + !last else guides)
            }
        }
        grow(null, 1, emptyList())
        return out
    }

    /** 画的几行 [rows]（照树的先后）和没画的在跑的有几个 [more]（写「还有 N 个」，连孙辈）。 */
    data class Shown(val rows: List<Row>, val more: Int)

    /**
     * 列着的 [rows] 里画哪几行：这一路上的（[Row.onPath]）都画；还有余量（不到 [most] 行）时照树的先后补上别的。没在看子代理时就是前 [most] 行。
     * 画的照列着的先后排。[Shown.more] 是没画出来的、在跑的有几个（收着的孩子不算：它们在父亲那一行的「（+N）」里）。
     */
    fun shown(rows: List<Row>, most: Int = MOST): Shown {
        if (rows.size <= most) return Shown(rows, 0)
        var room = (most - rows.count { it.onPath }).coerceAtLeast(0)
        val picked = ArrayList<Row>()
        val hidden = ArrayList<Row>()
        for (r in rows) {
            when {
                r.onPath -> picked += r
                room > 0 -> { picked += r; room-- }
                else -> hidden += r
            }
        }
        return Shown(relink(picked), hidden.count { it.job.running })
    }

    /**
     * 只画了其中几行时连线照画出来的几行重算：[Row.last] 是同一个父亲下画出来的孩子里的最后一个（没画出来的弟弟不算，不然 `├` 下面和
     * 祖先那一列的 `│` 往下伸到没有东西的地方），[Row.guides] 里每个祖先那一格也照它算。这一路上的各辈都画，祖先一定在 [rows] 里。
     * 终端 `ui/agents.rs` 的连线照整列算、只裁窗口，没有这一步（2026-12-07 项目主人看着真机上悬着的 `│` 要求改）。
     */
    private fun relink(rows: List<Row>): List<Row> {
        val byId = rows.associateBy { it.job.job }
        val seenParents = HashSet<String?>()
        val lastOf = HashMap<String, Boolean>()
        for (r in rows.asReversed()) lastOf[r.job.job] = seenParents.add(r.parentKey)
        return rows.map { r ->
            // 第 2 层到父亲那一层，各祖先后面还有没有画出来的弟弟
            val chain = ArrayList<Boolean>()
            var at = r.parentKey?.let(byId::get)
            while (at != null && at.depth >= 2) {
                chain += !lastOf.getValue(at.job.job)
                at = at.parentKey?.let(byId::get)
            }
            val guides = if (chain.size == r.depth - 2) chain.asReversed() else r.guides
            r.copy(last = lastOf.getValue(r.job.job), guides = guides)
        }
    }

    /** 缩进最多几层（终端 `indent_cap`）：这一行能放 [columns] 个字宽（一个字宽同终端的一列）时，每 12 列给一层，至少 1 层、至多 3 层。 */
    fun indentCap(columns: Int): Int = (columns / COLUMNS_PER_LEVEL).coerceIn(1, INDENT_MAX)

    /**
     * 名字前面画什么（终端 `branch_lead`）：[guides] 是前面那几格各画不画 `│`（第 1 层是空的），[last] 决定最后一格是 `└` 还是 `├`（第 1 层
     * 没有这一格，[elbow] 是 false），[level] 是深过 [cap] 层时圆前面写的层数（`5›`），不深的是 null。
     */
    data class Lead(val guides: List<Boolean>, val elbow: Boolean, val last: Boolean, val level: Int?) {
        /** 一共几格（每格同圆点那一格宽）。 */
        val units: Int get() = guides.size + if (elbow) 1 else 0
    }

    fun lead(row: Row, cap: Int): Lead {
        if (row.depth <= 1) return Lead(emptyList(), elbow = false, last = row.last, level = null)
        val units = row.depth - 1
        val shown = if (units > cap) cap - 1 else units - 1
        return Lead(row.guides.take(shown), elbow = true, last = row.last, level = row.depth.takeIf { units > cap })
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
