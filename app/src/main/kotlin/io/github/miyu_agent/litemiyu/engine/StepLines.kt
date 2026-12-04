package io.github.miyu_agent.litemiyu.engine

/**
 * 时间线上一步那一行写什么（docs/02 第八节第 1 条，照 miyu-web `src/model/words.js` 的 `row`）：
 * `图标 名字 · 用时 · 对象 · 结果那一句 · +加 −减`，几段之间用「·」隔开，没有的段不写。
 *
 * 名字照终端界面的叫法（litemiyu2 `resources/tui/human/basesystem/` 的工具名、`text/` 的「思考中」「已思考」）；对象照终端那一行的
 * `subject`（读写改是文件，命令是短标题……）。执行命令有短标题时名字那一格就写短标题（[titled]），命令本身写在那一行下面
 * （[commandLines]）。认不得的工具用核心给的标题。这里只决定写哪一类字，字本身在界面的资源里（中英文各一份）。
 */
data class StepLine(
    val icon: StepIcon,
    /** 名字：资源里的叫法；是 null 时用 [label]（核心给的标题、模型写的短标题）。 */
    val name: StepName?,
    val label: String?,
    /** 名字那一格写的是模型起的短标题：长了截掉加省略号（别的名字不截）。 */
    val titled: Boolean,
    val subject: Subject?,
    /** 结果那一句（核心经 ACP 只在读图片时把它当结果的字给：「图片 1100×734」）。 */
    val said: Said?,
    /** 写入、修改成了的加、删行数（没有的是 0）。 */
    val added: Int,
    val removed: Int,
    /** 出错、被拦下：图标换成出错的，整行用错误色。 */
    val failed: Boolean,
    /**
     * 模型还在写这一步（[Step.preparing]）：名字写成「准备{名字}」（终端 `text.prepare`），图标那一格转圈、后面走表（一位小数，
     * miyu-web `is-preparing`），没有对象、结果；认不得的工具 [label] 是核心给的「准备……」原话。
     */
    val preparing: Boolean = false,
)

/** 次要的信息。 */
sealed interface Subject {
    /** [mono] 为真的用等宽字（路径、别的工具的对象）。 */
    data class Text(val text: String, val mono: Boolean) : Subject

    /** 就是这个会话的工作目录（界面写「工作目录」）。 */
    data object WorkDir : Subject
}

/** 结果那一句。 */
sealed interface Said {
    data class Text(val text: String) : Said

    /** 核心拦下没执行的命令。 */
    data object NotRun : Said
}

/** 每种工具一个图标（照 miyu-web `resources/timeline.json` 的 `icons`，lucide 的图标）。 */
enum class StepIcon { THINK, COMMAND, READ, WRITE, EDIT, HISTORY, AGENT, MESSAGE, ASK, JOBS, SESSIONS, USAGE, LOAD, SCHEDULE, TOOL, FAILED }

/** 资源里的叫法（界面照它取字）。 */
enum class StepName {
    THINKING, THOUGHT, RUN, READ, WRITE, EDIT, HISTORY, SUBAGENT, JOBS, MESSAGE, LOAD_TOOLS, SESSIONS, USAGE, ASK,
    PACKAGES, PACKAGE, SEND_MESSAGE, SCHEDULE,
}

/** 命令写在那一行下面的几行：最多 [StepLines.COMMAND_ROWS] 行，放不下时让出最后一行写「⋮」（[more]）。 */
data class CommandLines(val lines: List<String>, val more: Boolean)

object StepLines {
    /** 命令最多写几行（miyu-web `timeline.json` 的 `command_rows`）。 */
    const val COMMAND_ROWS = 8

    /** 思考收着时接在后面的那一小段最多几个字（`peek_chars`）。 */
    const val PEEK_CHARS = 160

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
        "load_tools" to Face(StepName.LOAD_TOOLS, StepIcon.LOAD, null),
        "sessions" to Face(StepName.SESSIONS, StepIcon.SESSIONS, null),
        "session_usage" to Face(StepName.USAGE, StepIcon.USAGE, null),
        "ask_user" to Face(StepName.ASK, StepIcon.ASK, null),
        "packages" to Face(StepName.PACKAGES, StepIcon.TOOL, "package"),
        "package" to Face(StepName.PACKAGE, StepIcon.TOOL, "install"),
        "send_message" to Face(StepName.SEND_MESSAGE, StepIcon.MESSAGE, "to"),
        "schedule_wakeup" to Face(StepName.SCHEDULE, StepIcon.SCHEDULE, "reason"),
    )

    /** 工具 [tool] 的叫法（后台面板写子代理在调什么工具）；认不得的是 null。 */
    fun nameOf(tool: String?): StepName? = faces[tool]?.name

    /** 次要的信息要取 rawInput 里的哪一格（[Steps] 做 [Step] 时照它取 [Step.arg]）。 */
    fun argOf(tool: String?): String? = faces[tool]?.arg

    fun failed(step: Step): Boolean = step.status == StepStatus.FAILED || step.status == StepStatus.REFUSED

    fun of(step: Step, cwd: String): StepLine {
        if (step.kind == StepKind.THOUGHT) {
            val name = if (step.endedAt == null) StepName.THINKING else StepName.THOUGHT
            return StepLine(StepIcon.THINK, name, null, false, null, null, 0, 0, false)
        }
        val bad = failed(step)
        val face = faces[step.tool] ?: kindFace(step.kind)
        if (step.preparing) {
            return StepLine(face?.icon ?: StepIcon.TOOL, face?.name, step.title.ifBlank { step.tool.orEmpty() }, false, null, null, 0, 0, false, preparing = true)
        }
        val icon = if (bad) StepIcon.FAILED else face?.icon ?: StepIcon.TOOL
        val said = if (step.status == StepStatus.REFUSED) Said.NotRun else null
        if (face == null) {
            return StepLine(icon, null, step.title.ifBlank { step.tool.orEmpty() }, false, null, said, 0, 0, bad)
        }
        return when (face.name) {
            // 有短标题的只写短标题（miyu-web 2026-11-12：前面的终端图标、下面的命令认得出是命令）；没写的照旧「执行命令」。
            StepName.RUN -> {
                val title = step.description?.takeIf { it.isNotBlank() }
                StepLine(icon, if (title == null) StepName.RUN else null, title, title != null, null, said, 0, 0, bad)
            }
            StepName.READ, StepName.WRITE, StepName.EDIT -> {
                // 没改成的（出错、被拒）不写加减，免得看着像改了。
                val added = if (bad) 0 else step.diffs.sumOf { it.added }
                val removed = if (bad) 0 else step.diffs.sumOf { it.removed }
                val subject = (step.path ?: step.arg)?.let { relative(it, cwd) }
                StepLine(icon, face.name, null, false, subject, said ?: readSaid(step), added, removed, bad)
            }
            // 发给了谁核心认出来了的（docs/02 第二十二节）：写那个会话、子代理的名字（不是编号），点了切过去
            StepName.SEND_MESSAGE -> {
                val who = step.peer?.let { it.title ?: it.short }
                StepLine(icon, face.name, null, false, (who ?: step.arg)?.let { Subject.Text(firstLine(it), mono = who == null) }, said, 0, 0, bad)
            }
            else -> StepLine(icon, face.name, null, false, step.arg?.let { Subject.Text(firstLine(it), mono = true) }, said, 0, 0, bad)
        }
    }

    /** 读图片：核心把「图片 1100×734」当结果的字给（输出是图，不是字）；读别的文件结果是文件的内容，不写。 */
    private fun readSaid(step: Step): Said? {
        if (step.kind != StepKind.READ || !isImage(step.path) || step.status != StepStatus.DONE) return null
        val line = step.text.trim()
        return if (line.isNotEmpty() && '\n' !in line && line.length <= 80) Said.Text(line) else null
    }

    private val IMAGE_EXT = setOf("png", "jpg", "jpeg", "webp", "gif", "bmp", "heic", "heif")

    /** 路径看起来是图片（读图片的一步下面接小图）。 */
    fun isImage(path: String?): Boolean {
        val p = path ?: return false
        val dot = p.lastIndexOf('.')
        return dot > p.lastIndexOf('/') && p.substring(dot + 1).lowercase() in IMAGE_EXT
    }

    /** 命令写在那一行下面的几行；不是命令、命令还没有字的是 null。 */
    fun commandLines(step: Step): CommandLines? {
        if (step.kind != StepKind.COMMAND) return null
        val command = step.command?.trimEnd()?.takeIf { it.isNotEmpty() } ?: return null
        val lines = command.split('\n')
        return if (lines.size > COMMAND_ROWS) CommandLines(lines.take(COMMAND_ROWS - 1), true) else CommandLines(lines, false)
    }

    /**
     * 思考收着时接在那一行后面的一小段（miyu-web `peek`）：最后 [PEEK_CHARS] 个字，去掉 Markdown 的记号，空白压成一个空格。
     * 截掉了前面的打头写「…」；截在一个英文词中间的，那半个词不要。
     */
    fun peek(text: String): String {
        val raw = if (text.length > PEEK_CHARS * 4) text.substring(text.length - PEEK_CHARS * 4) else text
        val flat = plainMarkdown(raw).replace(SPACES, " ").trim()
        if (flat.length <= PEEK_CHARS) return flat
        val from = flat.length - PEEK_CHARS + 1
        var tail = flat.substring(from)
        if (isWord(flat[from - 1]) && tail.isNotEmpty() && isWord(tail[0])) tail = tail.replace(LEADING_WORD, "")
        return "…$tail"
    }

    private fun isWord(c: Char): Boolean = c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c == '_'

    private val SPACES = Regex("\\s+")
    private val LEADING_WORD = Regex("^\\w+\\s*")
    private val LINK = Regex("!?\\[([^\\]\\n]*)]\\([^)\\n]*\\)")
    private val LINE_MARK = Regex("(?m)^[ \\t]{0,3}(?:#{1,6}[ \\t]+|>[ \\t]?|(?:[-*+]|\\d+[.)])[ \\t]+)")
    private val EMPHASIS = Regex("\\*\\*|__|`+")

    /** 去掉 Markdown 的记号（miyu-web `plainMarkdown`）：链接只留字，行首的标题、引用、列表记号拿掉，`**`、`__`、反引号拿掉。 */
    fun plainMarkdown(text: String): String = text.replace(LINK, "$1").replace(LINE_MARK, "").replace(EMPHASIS, "")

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
