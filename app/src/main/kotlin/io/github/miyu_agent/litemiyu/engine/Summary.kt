package io.github.miyu_agent.litemiyu.engine

/**
 * 一段收起那一行（docs/02 第八节第 1 条，照终端 lm2-ui `ui/timeline/summary.rs`；miyu-web 是核心算好的同一种写法）：
 * 一格一格用「·」接起来，界面照 [Cell.kind] 取字（中英文各一份）。
 *
 * - 只想过：「思考了 26s」；
 * - 打头：一段里只有一条命令、它有短标题 → 短标题；否则命令、子代理、留言、别的会话的留言、别的工具、编辑，先有哪样写哪样；
 * - 别的类依次跟在后面（打头写过的不再写），再是思考、出错、用时；
 * - 编辑那一格后面接加减的总行数；只有一条有短标题的命令、它出错了：整行用错误色（[failed]）。
 * - 载入的历史没有真的用时（[Step.timed]）：只想过的写「思考」（[Kind.THOUGHT]），别的不写用时那一格。
 */
data class SummaryLine(val cells: List<Cell>, val failed: Boolean, val added: Int, val removed: Int) {
    enum class Kind { THOUGHT_FOR, THOUGHT, TITLE, RAN, SPAWNED, MESSAGED, MESSAGED_SESSIONS, USED, MADE, EDITS, AGENTS, MESSAGES, TOOLS, THOUGHTS, ERRORS, TOOK }

    /** [count] 是这一类的个数；[text] 是短标题；[ms] 是用时（[Kind.THOUGHT_FOR]、[Kind.TOOK]）。编辑那一格后面接加减（[Kind.MADE]、[Kind.EDITS]）。 */
    data class Cell(val kind: Kind, val count: Int = 0, val text: String = "", val ms: Long = 0)

    companion object {
        /**
         * [live] 为真的是还在进行的一段（点开它时打头的那一行，docs/02 第八节第 1 条）：不写用时（还在走，写死的数是错的），
         * 只想过的写「N 次思考」。
         */
        fun of(steps: List<Step>, now: Long, live: Boolean = false): SummaryLine {
            val t = Tally.of(steps, now)
            if (t.doers == 0) {
                val cell = when {
                    live -> Cell(Kind.THOUGHTS, t.thoughts)
                    t.timed -> Cell(Kind.THOUGHT_FOR, ms = t.thinkingMs)
                    else -> Cell(Kind.THOUGHT)
                }
                return SummaryLine(listOf(cell), false, 0, 0)
            }
            val cells = ArrayList<Cell>()
            val lead = when {
                t.commandTitle != null -> Cell(Kind.TITLE, text = t.commandTitle)
                t.commands > 0 -> Cell(Kind.RAN, t.commands)
                t.agents > 0 -> Cell(Kind.SPAWNED, t.agents)
                t.messages > 0 -> Cell(Kind.MESSAGED, t.messages)
                t.sessionMessages > 0 -> Cell(Kind.MESSAGED_SESSIONS, t.sessionMessages)
                t.tools > 0 -> Cell(Kind.USED, t.tools)
                else -> Cell(Kind.MADE, t.edits)
            }
            cells += lead
            if (lead.kind != Kind.MADE && t.edits > 0) cells += Cell(Kind.EDITS, t.edits)
            if (lead.kind != Kind.SPAWNED && t.agents > 0) cells += Cell(Kind.AGENTS, t.agents)
            if (lead.kind != Kind.MESSAGED && t.messages > 0) cells += Cell(Kind.MESSAGES, t.messages)
            if (lead.kind != Kind.MESSAGED_SESSIONS && t.sessionMessages > 0) cells += Cell(Kind.MESSAGED_SESSIONS, t.sessionMessages)
            if (lead.kind != Kind.USED && t.tools > 0) cells += Cell(Kind.TOOLS, t.tools)
            if (t.thoughts > 0) cells += Cell(Kind.THOUGHTS, t.thoughts)
            if (t.errors > 0) cells += Cell(Kind.ERRORS, t.errors)
            if (t.timed && !live) cells += Cell(Kind.TOOK, ms = t.spanMs)
            val failed = t.commandTitle != null && t.lone && t.errors > 0
            return SummaryLine(cells, failed, t.added, t.removed)
        }
    }
}

/**
 * 在转圈的那一步（miyu-web `model/timeline.js` 的 `active`）：还在写的思考是最后那一步；不然是最前面那个没结果的（核心不报哪一个
 * 开始跑了，排在前面的就是在跑的那个）。都有结果了是 -1。
 */
fun activeStep(steps: List<Step>): Int {
    val last = steps.lastOrNull()
    if (last != null && last.kind == StepKind.THOUGHT && last.endedAt == null) return steps.size - 1
    return steps.indexOfFirst { it.status == StepStatus.RUNNING || it.status == StepStatus.PENDING }
}

/** 这一步还没做完：在写的思考、在跑的、排着等确认的、模型还在写参数的。 */
fun Step.unfinished(): Boolean =
    if (kind == StepKind.THOUGHT) endedAt == null else preparing || status == StepStatus.RUNNING || status == StepStatus.PENDING

/**
 * 进行中的一段收着时那一行写哪一步（docs/02 第八节第 1 条，项目主人 2026-12-05 定）：还没做完的里最晚开始的（步骤照开始的先后排）；
 * 都做完了，留着最晚做完的那一步（两步之间的空当不闪成空的；同一刻做完的取后开始的）。没有步骤是 -1。
 */
fun headStep(steps: List<Step>): Int {
    for (k in steps.indices.reversed()) if (steps[k].unfinished()) return k
    var at = -1
    var end = Long.MIN_VALUE
    for ((k, s) in steps.withIndex()) {
        val e = s.endedAt ?: s.startedAt
        if (e >= end) {
            end = e
            at = k
        }
    }
    return at
}
