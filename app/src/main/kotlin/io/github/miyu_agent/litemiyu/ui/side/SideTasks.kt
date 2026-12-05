package io.github.miyu_agent.litemiyu.ui.side

import io.github.miyu_agent.litemiyu.acp.Job
import io.github.miyu_agent.litemiyu.acp.JobList

/**
 * 右侧边栏「后台任务」那张卡的纯逻辑（docs/02 第十八节），照 miyu-web 仪表盘 `packages/dashboard/model.js`（`taskTree`、`counts`、`badgeOf`、
 * `stoppable`、`rowsOf`）和 `src/lib/jobs.js`（`tasksFromStatus`、`compareJobs`）：任务怎么挂成树、怎么摊成一行行（做完的顶层收成「已完成（N）」，
 * 同一层兄弟太多收成「(N)」）、右上角开关上的提醒点。
 *
 * 核心经 ACP 只给这个会话自己派的（子代理再派的孙辈不在父会话的列表里，子会话也不是开在这条连接上的会话，取不到它自己的列表；docs/01
 * 第十一、十五节），所以现在的树只有一层，[Node.kids] 一直是空的；照 miyu-web 留着这一层，核心以后给了就能挂上。
 */
object SideTasks {
    /** 一个任务连它下面挂着的。[key] 是「派它的会话:编号」（同 miyu-web），停它照 [owner]。 */
    data class Node(val job: Job, val owner: String, val kids: List<Node> = emptyList()) {
        val key: String get() = "$owner:${job.job}"
    }

    /** 它和它下面的都结束了（收进「已完成」照这个：子代理做完了、它起的后台命令还在跑的不算，miyu-web `settled`）。 */
    fun settled(n: Node): Boolean = !n.job.running && n.kids.all(::settled)

    /**
     * 一棵树（miyu-web `taskTree` + `tasksFromStatus`）：在跑的在前，结束的在后，各照编号从新到旧（`j2` 在 `j2.1` 前面，`j2.9` 在 `j10` 前面）。
     * [owner] 是派它们的会话（正在看的主会话）。
     */
    fun tree(owner: String, list: JobList): List<Node> {
        val newer = Comparator<Job> { a, b -> compareJobs(b.job, a.job) }
        val (running, ended) = list.jobs.partition { it.running }
        return (running.sortedWith(newer) + ended.sortedWith(newer)).map { Node(it, owner) }
    }

    /** 任务编号照一段一段的数比（miyu-web `compareJobs`）；不是 `j数.数` 写法的照字比。 */
    fun compareJobs(a: String, b: String): Int {
        val pa = parts(a)
        val pb = parts(b)
        if (pa == null || pb == null) return a.compareTo(b)
        for (i in 0 until maxOf(pa.size, pb.size)) {
            if (i >= pa.size) return -1
            if (i >= pb.size) return 1
            if (pa[i] != pb[i]) return pa[i].compareTo(pb[i])
        }
        return 0
    }

    private fun parts(id: String): List<Long>? =
        if (id.length < 2 || id[0] != 'j') null else id.substring(1).split('.').map { it.toLongOrNull() ?: return null }

    /** 整棵树摊平。 */
    fun flat(tree: List<Node>): List<Node> = tree.flatMap { listOf(it) + flat(it.kids) }

    /**
     * 右上角开关上的提醒点（miyu-web `badgeOf`）：开着的不画；有在跑的转圈。[running] 是核心列表里在跑的个数（[JobList.running]，卡片头上
     * 「N 个运行中」、用量那一行的入口同一个数；miyu-web 的 `counts` 连子任务一起数，核心不给孙辈，就是这一个数）。等人的橙点、新展示的
     * 圆点核心没有对应的东西。
     */
    enum class Badge { RUNNING }

    fun badge(running: Int, open: Boolean): Badge? = if (!open && running > 0) Badge.RUNNING else null

    /** 全部停止停哪几个：停一个子代理连它派的一起停，它下面的不再单停（miyu-web `stoppable`）。 */
    fun stoppable(tree: List<Node>): List<Node> = tree.flatMap { if (it.job.running) listOf(it) else stoppable(it.kids) }

    /**
     * 一行：一个任务（[depth] 第几层，[guides] 上面每一层还没完的要不要穿一道竖线，[last] 是不是这一层最后一个），收起来的兄弟（[More]），
     * 展开了的兄弟最后那一行「收起」（[Less]），做完的顶层（[Done]，开着的时候它后面接着那几个）。
     */
    sealed interface Row {
        data class Task(val node: Node, val depth: Int, val guides: List<Boolean>, val last: Boolean, val hasKids: Boolean, val open: Boolean) : Row
        data class More(val parent: String, val depth: Int, val guides: List<Boolean>, val count: Int, val running: Boolean) : Row
        data class Less(val parent: String, val depth: Int, val guides: List<Boolean>) : Row
        data class Done(val count: Int, val open: Boolean) : Row
    }

    /** 同一层兄弟多于这么多才收；收的时候露前几个（miyu-web `SIBLINGS_MAX`、`SIBLINGS_SHOWN`）。 */
    const val SIBLINGS_MAX = 3
    const val SIBLINGS_SHOWN = 2

    /**
     * 摊成一行行（miyu-web `rowsOf`）：在跑的顶层照先后，做完的顶层收在最后一行「✓ 已完成（N）」（[doneOpen] 的接着列出来）；子任务挂在下面，
     * 人收起了的（[collapsed]）不露；同一层兄弟多于 3 个、没被展开（[expanded]）的只露前 2 个，剩下的收成一行；展开了的最后一行「收起」。
     */
    fun rows(tree: List<Node>, collapsed: Set<String> = emptySet(), expanded: Set<String> = emptySet(), doneOpen: Boolean = false): List<Row> {
        val out = ArrayList<Row>()
        fun walk(list: List<Node>, depth: Int, guides: List<Boolean>, parent: String) {
            val many = depth > 0 && list.size > SIBLINGS_MAX
            val fold = many && parent !in expanded
            val shown = if (fold) list.take(SIBLINGS_SHOWN) else list
            shown.forEachIndexed { i, node ->
                val last = !many && i == shown.lastIndex
                val hasKids = node.kids.isNotEmpty()
                val open = hasKids && node.key !in collapsed
                out += Row.Task(node, depth, guides, last, hasKids, open)
                if (open) walk(node.kids, depth + 1, guides + !last, node.key)
            }
            if (fold) {
                val rest = list.drop(SIBLINGS_SHOWN)
                out += Row.More(parent, depth, guides, rest.size, rest.any { !settled(it) })
            } else if (many) {
                out += Row.Less(parent, depth, guides)
            }
        }
        val top = tree.filterNot(::settled)
        val done = tree.filter(::settled)
        walk(top, 0, emptyList(), "")
        if (done.isNotEmpty()) {
            out += Row.Done(done.size, doneOpen)
            if (doneOpen) walk(done, 0, emptyList(), "")
        }
        return out
    }
}
