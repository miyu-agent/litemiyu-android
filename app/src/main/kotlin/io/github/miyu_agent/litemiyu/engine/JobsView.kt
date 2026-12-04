package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.acp.Job
import io.github.miyu_agent.litemiyu.acp.JobKind
import io.github.miyu_agent.litemiyu.acp.JobList
import io.github.miyu_agent.litemiyu.acp.JobState

/**
 * 后台任务的界面要的几样（纯函数，docs/02 第十六节）：状态行的入口写什么、面板里一组怎么排、一行写什么、「全部停止」露不露。
 * 写法照终端（`lm2-ui/src/jobs.rs`、`ui/jobs_panel.rs`、`ui/footer.rs`）和 miyu-web（`packages/jobs/`），对照记在帮手五十三的笔记里。
 */
object JobsView {
    /**
     * 状态行的入口（终端底栏的后台按钮、miyu-web 输入框下面那一行的「N 个后台任务」）。只有后台命令在跑写终端的「N 个后台命令」
     * （[tasks] 假，只数命令）；有子代理在跑写 miyu-web 的「N 个后台任务」（[tasks] 真，命令和子代理一起数）。没有在跑的不画（null）。
     */
    data class Badge(val count: Int, val tasks: Boolean)

    fun badge(list: JobList): Badge? = when {
        list.agents > 0 -> Badge(list.running, tasks = true)
        list.commands > 0 -> Badge(list.commands, tasks = false)
        else -> null
    }

    /** 面板里的一行：一个任务，或者「已收起 N 个」「收起已结束的」那一行（[Fold]）。 */
    sealed interface Row {
        data class Item(val job: Job) : Row
        data class Fold(val hidden: Int, val open: Boolean) : Row
    }

    /**
     * 一组（后台命令或者子代理）怎么排（终端 `jobs.rs` 的 rows）：在跑的在前，照开始的先后；结束了的只有一个照列；多于一个时只露最近结束的
     * 那一个，下面一行「已收起 N 个」，点开以后结束的照开始的先后全列，最后一行「收起已结束的」。
     */
    fun rows(jobs: List<Job>, kind: JobKind, showEnded: Boolean): List<Row> {
        val mine = jobs.filter { it.kind == kind }
        val running = mine.filter { it.running }.sortedBy { it.startedAt ?: Long.MAX_VALUE }
        val ended = mine.filter { !it.running }
        val out = ArrayList<Row>()
        running.mapTo(out) { Row.Item(it) }
        when {
            ended.size <= 1 -> ended.mapTo(out) { Row.Item(it) }
            showEnded -> {
                ended.sortedBy { it.startedAt ?: Long.MAX_VALUE }.mapTo(out) { Row.Item(it) }
                out += Row.Fold(ended.size - 1, open = true)
            }
            else -> {
                out += Row.Item(ended.maxBy { it.endedAt ?: it.startedAt ?: 0L })
                out += Row.Fold(ended.size - 1, open = false)
            }
        }
        return out
    }

    /** 这一组里结束了的、收起来时看不见的有没有 [job]（面板定位到它时先把这一组展开）。 */
    fun hiddenWhenFolded(jobs: List<Job>, kind: JobKind, job: String): Boolean =
        rows(jobs, kind, showEnded = false).none { it is Row.Item && it.job.job == job } && jobs.any { it.job == job && it.kind == kind }

    /**
     * 一行的名字（终端 `jobs.rs` 的 headline）：后台命令写命令本身，多行的只写第一行、后面接「 …」；拿不到命令的写派它时的说明。
     * 子代理写它的名字，fork 出来的前面一个分叉记号（终端 plain 图标 `⑂ `）。
     */
    fun headline(job: Job): String {
        if (job.kind == JobKind.AGENT) return (if (job.fork) "⑂ " else "") + job.title
        val cmd = job.command?.trim()?.takeIf { it.isNotEmpty() } ?: return job.title
        val first = cmd.lineSequence().first().trimEnd()
        return if (cmd.contains('\n')) "$first …" else first
    }

    /** 停一个之前问的那一句里写的名字：太长的（很长的一行命令）截到 [max] 个字、接「…」，免得对话框被撑满一屏。 */
    fun short(text: String, max: Int = 120): String {
        val n = text.codePointCount(0, text.length)
        return if (n <= max) text else text.substring(0, text.offsetByCodePoints(0, max)).trimEnd() + "…"
    }

    /** 状态那一格的颜色（终端 `jobs_panel.rs`）：失败（退出码不是 0、被信号杀掉）红；超时、输出太大、太频繁黄；别的暗。 */
    enum class Tone { DIM, ERROR, WARN }

    fun tone(job: Job): Tone = when {
        job.state == JobState.FAILED -> Tone.ERROR
        job.warned -> Tone.WARN
        else -> Tone.DIM
    }

    /**
     * 结束了的状态：核心写好的那一句（终端面板的字「（完成 3s）」「（失败 · 退出码 1）」）去掉外面的括号（手机上不要终端的括号，
     * miyu-web 的状态也不带）。在跑的不用它：界面照 [Job.startedAt] 自己走表（「运行中 {用时}」）。
     */
    fun endedLabel(job: Job): String {
        val t = job.label.trim()
        return when {
            t.startsWith("（") && t.endsWith("）") -> t.substring(1, t.length - 1)
            t.startsWith("(") && t.endsWith(")") -> t.substring(1, t.length - 1)
            else -> t
        }.trim()
    }

    /** 在跑的用了多久（毫秒）：照开始的时刻算；核心没给时刻的用取列表那一刻的 [Job.tookMs]。 */
    fun runningMs(job: Job, now: Long): Long = job.startedAt?.let { (now - it).coerceAtLeast(0) } ?: (job.tookMs ?: 0)

    /** 用时的写法同终端 `meter::clock`：`5s`、`2m 05s`、`1h 02m 05s`（核心写好的那几句也是这样写的）。 */
    fun clock(ms: Long): String {
        val total = ms / 1000
        val h = total / 3600
        val m = total % 3600 / 60
        val s = total % 60
        return when {
            h > 0 -> "${h}h ${pad(m)}m ${pad(s)}s"
            m > 0 -> "${m}m ${pad(s)}s"
            else -> "${s}s"
        }
    }

    private fun pad(v: Long) = if (v < 10) "0$v" else "$v"

    /**
     * 「全部停止」露不露（miyu-web：活着的至少 2 个才露，免得和那一行的「停止」重复）：这一轮在跑算一个，加上在跑的后台命令、子代理；
     * 开着的循环、挂着的定时触发也算一个（全部停止连它一起停，docs/01 第二十节第四小节，同终端 `/stop`）。
     */
    fun stopAllShown(turnRunning: Boolean, list: JobList, looping: Boolean = false): Boolean =
        (if (turnRunning) 1 else 0) + list.running + (if (looping) 1 else 0) >= 2

    /** 被打断的一轮下面写「后台仍有 N 个任务在运行」的 N（miyu-web `entries.js`：照会话现在的列表数在跑的，都结束了就不写）。 */
    fun stillRunning(list: JobList): Int = list.running

    /** 输出被截了前面的：第一行可能只剩半截，去掉（终端面板只露最后几行）。 */
    fun tail(text: String, truncated: Boolean): String =
        if (truncated && '\n' in text) text.substringAfter('\n') else text
}
