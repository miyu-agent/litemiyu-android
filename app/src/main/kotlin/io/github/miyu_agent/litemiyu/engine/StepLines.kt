package io.github.miyu_agent.litemiyu.engine

/**
 * 时间线上一步那一行写什么（docs/02 第七节第 1 条）：`[图标] 说明　次要的信息　[状态]`。
 *
 * 说明照终端界面的叫法（litemiyu2 `resources/tui/human/basesystem/` 里中英文两份的工具名，`resources/tui/text/` 里的「思考中」「已思考」）；
 * 次要的信息照终端那一行的「对象」（同一份文件里每个工具的 `subject`：读写改是文件，命令是命令本身……）。
 * 认不得的工具用核心给的标题。这里只决定写哪一类字，字本身在界面的资源里（中英文各一份）。
 */
data class StepLine(
    val icon: StepIcon,
    /** 说明：资源里的叫法；是 null 时用 [label]（核心给的标题、模型写的短标题）。 */
    val name: StepName?,
    val label: String?,
    val subject: Subject?,
    /** 写入、修改成了的加、删行数（没有的是 0）。 */
    val added: Int,
    val removed: Int,
    /**
     * 为真时这一行分成两行：上面是说明（模型给命令写的短标题），下面是命令本身。手机的宽度放不下「说明 + 命令」挤在一行，
     * 挤在一起时命令被省略得只剩几个字（2026-12-03 真机上「cat…ate」）。
     */
    val stacked: Boolean = false,
)

/** 次要的信息。 */
sealed interface Subject {
    /** [mono] 为真的是命令、路径（等宽）；思考的那一句是普通字体。 */
    data class Text(val text: String, val mono: Boolean) : Subject

    /** 就是这个会话的工作目录（界面写「工作目录」）。 */
    data object WorkDir : Subject
}

/** 每种工具一个图标。 */
enum class StepIcon { THINK, COMMAND, READ, WRITE, EDIT, HISTORY, AGENT, MESSAGE, ASK, JOBS, PACKAGE, SCHEDULE, TOOL }

/** 资源里的叫法（界面照它取字）。 */
enum class StepName {
    THINKING, THOUGHT, RUN, READ, WRITE, EDIT, HISTORY, SUBAGENT, JOBS, MESSAGE, LOAD_TOOLS, SESSIONS, USAGE, ASK,
    PACKAGES, PACKAGE, SEND_MESSAGE, SCHEDULE,
}

object StepLines {
    /** 终端的工具：叫法、图标、次要的信息取 rawInput 的哪一格（同 `human/basesystem` 的 `subject`）。 */
    private class Face(val name: StepName, val icon: StepIcon, val arg: String?)

    private val faces = mapOf(
        "read" to Face(StepName.READ, StepIcon.READ, "file_path"),
        "write" to Face(StepName.WRITE, StepIcon.WRITE, "file_path"),
        "edit" to Face(StepName.EDIT, StepIcon.EDIT, "file_path"),
        "shell" to Face(StepName.RUN, StepIcon.COMMAND, "command"),
        "history" to Face(StepName.HISTORY, StepIcon.HISTORY, "query"),
        "subagent" to Face(StepName.SUBAGENT, StepIcon.AGENT, "description"),
        "agent" to Face(StepName.SUBAGENT, StepIcon.AGENT, "description"),
        "jobs" to Face(StepName.JOBS, StepIcon.JOBS, "action"),
        "message_agent" to Face(StepName.MESSAGE, StepIcon.MESSAGE, "to"),
        "load_tools" to Face(StepName.LOAD_TOOLS, StepIcon.TOOL, null),
        "sessions" to Face(StepName.SESSIONS, StepIcon.JOBS, null),
        "session_usage" to Face(StepName.USAGE, StepIcon.JOBS, null),
        "ask_user" to Face(StepName.ASK, StepIcon.ASK, null),
        "packages" to Face(StepName.PACKAGES, StepIcon.PACKAGE, "package"),
        "package" to Face(StepName.PACKAGE, StepIcon.PACKAGE, "install"),
        "send_message" to Face(StepName.SEND_MESSAGE, StepIcon.MESSAGE, "to"),
        "schedule_wakeup" to Face(StepName.SCHEDULE, StepIcon.SCHEDULE, "reason"),
    )

    /** 次要的信息要取 rawInput 里的哪一格（[Steps] 做 [Step] 时照它取 [Step.arg]）。 */
    fun argOf(tool: String?): String? = faces[tool]?.arg

    fun of(step: Step, cwd: String): StepLine {
        if (step.kind == StepKind.THOUGHT) {
            val running = step.endedAt == null
            // 思考的那一句：跑着的写最新的一行（看得出在想什么），想完的写第一行。
            val lines = step.text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }
            val line = if (running) lines.lastOrNull() else lines.firstOrNull()
            return StepLine(
                StepIcon.THINK,
                if (running) StepName.THINKING else StepName.THOUGHT,
                null,
                line?.let { Subject.Text(it, mono = false) },
                0,
                0,
            )
        }
        val face = faces[step.tool] ?: kindFace(step.kind)
        val failed = step.status == StepStatus.FAILED || step.status == StepStatus.REFUSED
        val added = if (failed) 0 else step.diffs.sumOf { it.added }
        val removed = if (failed) 0 else step.diffs.sumOf { it.removed }
        if (face == null) {
            return StepLine(StepIcon.TOOL, null, step.title.ifBlank { step.tool.orEmpty() }, null, added, removed)
        }
        return when (face.name) {
            // 命令：模型写了短标题的，说明写短标题（终端「执行命令有短标题的只写短标题」），命令本身另起一行；没写的一行
            // 「执行命令 命令」。
            StepName.RUN -> {
                val command = step.command ?: step.title.removePrefix("Run ").takeIf { step.title.startsWith("Run ") }
                StepLine(
                    face.icon,
                    if (step.description == null) StepName.RUN else null,
                    step.description,
                    command?.let { Subject.Text(firstLine(it), mono = true) },
                    0,
                    0,
                    stacked = step.description != null && command != null,
                )
            }
            StepName.READ, StepName.WRITE, StepName.EDIT ->
                StepLine(face.icon, face.name, null, (step.path ?: step.arg)?.let { relative(it, cwd) }, added, removed)
            else -> StepLine(face.icon, face.name, null, step.arg?.let { Subject.Text(firstLine(it), mono = false) }, added, removed)
        }
    }

    /** 核心没给工具名（规范的对端）时照 kind 归类。 */
    private fun kindFace(kind: StepKind): Face? = when (kind) {
        StepKind.COMMAND -> faces.getValue("shell")
        StepKind.READ -> faces.getValue("read")
        StepKind.EDIT -> faces.getValue("edit")
        else -> null
    }

    private fun firstLine(s: String): String {
        val t = s.trim()
        val nl = t.indexOf('\n')
        return if (nl < 0) t else t.substring(0, nl).trimEnd() + " …"
    }

    /**
     * 路径写成相对于工作目录 [cwd] 的：工作目录下面的写相对路径，工作目录本身是 [Subject.WorkDir]，工作目录以外的写完整路径
     * （界面上从中间省略）。共享存储的两种写法（`/sdcard`、`/storage/emulated/0`）当成一样的。模型写的相对路径原样。
     */
    fun relative(path: String, cwd: String): Subject {
        val p = canonical(path)
        if (!p.startsWith("/")) return if (p.isEmpty() || p == ".") Subject.WorkDir else Subject.Text(p.removePrefix("./"), true)
        val base = canonical(cwd)
        if (base.isEmpty()) return Subject.Text(p, true)
        if (p == base) return Subject.WorkDir
        if (base == "/") return Subject.Text(p.removePrefix("/"), true)
        return if (p.startsWith("$base/")) Subject.Text(p.substring(base.length + 1), true) else Subject.Text(p, true)
    }

    private fun canonical(path: String): String {
        var p = path.trim()
        for (alias in SHARED_ALIASES) {
            if (p == alias || p.startsWith("$alias/")) {
                p = SHARED + p.substring(alias.length)
                break
            }
        }
        while (p.length > 1 && p.endsWith("/")) p = p.dropLast(1)
        return p
    }

    private const val SHARED = "/storage/emulated/0"
    private val SHARED_ALIASES = listOf("/sdcard", "/storage/self/primary")
}
