package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.acp.Job
import io.github.miyu_agent.litemiyu.acp.JobKind
import kotlin.math.abs

/**
 * 时间线上放到后台的那一步派出的是列表里的哪个任务（纯函数）。核心的列表不带派它的那一步的编号（docs/01 第十一节），照内容对：
 * 后台命令是同一条命令（`shell` 的 `command` 和列表的 `command` 一样），子代理是同一个名字（`subagent` 的 `description` 和列表的
 * `title` 一样）；同样的几步（同一条命令派了几次）照时刻配最近的那一步（核心在那一步做完的那一刻派出，`startedAt` 和那一步的结束差几毫秒）。
 * 一步最多配一个任务。现场的、载入以后重放的都这样配（重放的步子带核心给的时刻，docs/01 第七节）。经命令派的子代理（[Step.inner] 里的
 * `subagent`）同样配；它不带时刻（核心不报内层调用的时刻），同名的几个照先后配。
 */
object JobLink {
    /** 每个配上了的步子 → 任务编号。 */
    fun of(segments: List<Step>, jobs: List<Job>): Map<String, String> {
        // 经命令派的子代理（`tool agent`）是外层 `shell` 那一步下面的一张卡片（[Step.inner]）：同原生派的一样配
        val steps = segments.flatMap { listOf(it) + it.inner }
        val out = HashMap<String, String>()
        val taken = HashSet<String>()
        for (job in jobs.sortedBy { it.startedAt ?: Long.MAX_VALUE }) {
            val pick = steps
                .filter { it.id !in taken && matches(it, job) }
                .minByOrNull { s -> job.startedAt?.let { abs((s.endedAt ?: s.startedAt) - it) } ?: -(s.endedAt ?: s.startedAt) }
                ?: continue
            taken += pick.id
            out[pick.id] = job.job
        }
        return out
    }

    /** 步子 [stepId] 派出的任务；配不上的是 null。 */
    fun jobOf(stepId: String, steps: List<Step>, jobs: List<Job>): String? = of(steps, jobs)[stepId]

    private fun matches(s: Step, job: Job): Boolean = when (job.kind) {
        JobKind.COMMAND -> s.tool == "shell" && s.command != null && s.command == job.command
        JobKind.AGENT -> (s.tool == "subagent" || s.tool == "agent") && s.description != null && s.description == job.title
    }
}
