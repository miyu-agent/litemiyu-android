package io.github.miyu_agent.litemiyu.engine

/**
 * 一条 shell 命令是不是只在调 `litemiyu tool …`（照终端 `lm2-ui/src/ui/timeline/calls.rs` 搬）：照命令的结构读，不照字符串找。
 *
 * 照 POSIX shell 的写法切成一条条简单命令（`;`、`&&`、`||`、`|`、换行隔开；单引号、双引号、反斜杠照 shell 的规矩；heredoc 的正文整段
 * 跳过；`2>&1`、`>/dev/null`、`< 文件` 这类重定向不算参数），再逐条看：
 *
 * - 头一个词是 `$LITEMIYU_BIN`（带不带引号、花括号都认）或者叫 `litemiyu` 的程序、第二个词是 `tool`、第三个词是工具名的，算一次调用；
 *   `tool list`、`tool search`、`tool help`、带 `--help`、`-h` 的只是查，核心不报内层调用，不算「只调工具」。
 * - 只打印、不改东西的几样（`echo`、`printf`、`date`、`true`、`:`、`sleep`、不带参数的 `cat`）不影响判断。
 * - 别的都算「混着别的命令」：别的程序、变量赋值、`$(…)` 和反引号、括号、`if`/`for` 这类关键字、后台的 `&`、写到 `/dev/null` 以外的
 *   文件的重定向。
 *
 * 结构只是一半：还要核心真的报了这么多次内层调用（[InnerLook.of]）。
 */
object ToolCalls {
    /** [calls]：调了几次 `litemiyu tool <名>`；[only]：至少调了一次，除此之外只有不改东西的那几样。 */
    data class Shape(val calls: Int, val only: Boolean)

    fun shape(command: String): Shape {
        val scan = Scan(command)
        scan.run()
        return Shape(scan.calls, scan.only && scan.calls > 0)
    }

    private val QUIET = setOf("echo", "printf", "date", "true", ":", "sleep")

    /** 核心给命令的环境变量（核心 `lm2_core::door::BIN`）。 */
    private const val BIN = "LITEMIYU_BIN"

    /** 这个词是不是 LiteMiyu 自己：`$LITEMIYU_BIN`、`${LITEMIYU_BIN}`，或者叫 `litemiyu` 的程序。 */
    private fun isBin(word: String): Boolean =
        word == "\$$BIN" || word == "\${$BIN}" || word.substringAfterLast('/') == "litemiyu"

    private class Scan(command: String) {
        private val chars: IntArray = command.codePoints().toArray()
        private var i = 0
        var only = true
        var calls = 0
        private val words = ArrayList<String>()

        /** 这一行里起了头、还没跳过正文的 heredoc：结束的那个词、是不是 `<<-`。 */
        private val heredocs = ArrayList<Pair<String, Boolean>>()

        private fun at(k: Int): Int = chars.getOrElse(i + k) { -1 }

        fun run() {
            while (true) {
                val c = at(0)
                if (c < 0) break
                when (c) {
                    ' '.code, '\t'.code, '\r'.code -> i++
                    '\n'.code -> {
                        i++
                        end()
                        skipHeredocs()
                    }
                    ';'.code -> {
                        i++
                        end()
                    }
                    '|'.code -> {
                        i += if (at(1) == '|'.code || at(1) == '&'.code) 2 else 1
                        end()
                    }
                    '&'.code -> when (at(1)) {
                        '&'.code -> {
                            i += 2
                            end()
                        }
                        // `&>文件`、`&>>文件`：标准输出、标准错误一起写到文件。
                        '>'.code -> {
                            i++
                            redirect()
                        }
                        // 放到后台：命令不等它，不算只调工具。
                        else -> {
                            i++
                            only = false
                            end()
                        }
                    }
                    '<'.code, '>'.code -> redirect()
                    '('.code, ')'.code -> {
                        i++
                        only = false
                    }
                    // 注释（词的开头才算）。
                    '#'.code -> while (at(0) >= 0 && at(0) != '\n'.code) i++
                    else -> {
                        val word = word()
                        // 紧挨着重定向的一串数字是文件描述符（`2>&1` 的 `2`），不是参数。
                        val fd = word.isNotEmpty() && word.all { it in '0'..'9' } && (at(0) == '<'.code || at(0) == '>'.code)
                        if (!fd) words += word
                    }
                }
            }
            end()
        }

        /** 读一个词：到空白或者运算符为止，引号里的照原样，反斜杠转义下一个字（接换行的是续行）。 */
        private fun word(): String {
            val out = StringBuilder()
            loop@ while (true) {
                val c = at(0)
                if (c < 0) break
                when (c) {
                    ' '.code, '\t'.code, '\r'.code, '\n'.code, ';'.code, '&'.code, '|'.code, '<'.code, '>'.code, '('.code, ')'.code -> break@loop
                    '\''.code -> {
                        i++
                        while (at(0) >= 0) {
                            val d = at(0)
                            i++
                            if (d == '\''.code) break
                            out.appendCodePoint(d)
                        }
                    }
                    '"'.code -> {
                        i++
                        while (at(0) >= 0) {
                            val d = at(0)
                            i++
                            when {
                                d == '"'.code -> break
                                d == '\\'.code -> {
                                    val next = at(0)
                                    if (next >= 0) {
                                        i++
                                        if (next != '\n'.code) out.appendCodePoint(next)
                                    }
                                }
                                d == '`'.code -> only = false
                                d == '$'.code && at(0) == '('.code -> only = false
                                else -> out.appendCodePoint(d)
                            }
                        }
                    }
                    '\\'.code -> {
                        i++
                        val next = at(0)
                        if (next >= 0) {
                            i++
                            if (next != '\n'.code) out.appendCodePoint(next)
                        }
                    }
                    '`'.code -> {
                        i++
                        only = false
                    }
                    else -> {
                        if (c == '$'.code && at(1) == '('.code) {
                            i++
                            only = false
                        } else {
                            i++
                            out.appendCodePoint(c)
                        }
                    }
                }
            }
            return out.toString()
        }

        /** 跳过空格、制表符，读下一个词。 */
        private fun nextWord(): String {
            while (at(0) == ' '.code || at(0) == '\t'.code) i++
            return word()
        }

        /** 从 `<` 或者 `>` 起的一个重定向：heredoc 记下结束的词；写到 `/dev/null` 以外的文件的不算只调工具；读文件、复制描述符照常。 */
        private fun redirect() {
            val first = at(0)
            i++
            val second = at(0)
            when {
                first == '<'.code && second == '<'.code -> {
                    i++
                    // `<<<`：here-string，下一个词是喂进去的字。
                    if (at(0) == '<'.code) {
                        i++
                        nextWord()
                        return
                    }
                    val dash = at(0) == '-'.code
                    if (dash) i++
                    heredocs += nextWord() to dash
                }
                // `<&3`、`<&-`；`<>文件` 能写，不算。
                first == '<'.code && second == '&'.code -> {
                    i++
                    nextWord()
                }
                first == '<'.code && second == '>'.code -> {
                    i++
                    nextWord()
                    only = false
                }
                first == '<'.code -> nextWord()
                // `>&2`、`>&-`：复制、关掉描述符；`>&文件` 是写文件。
                second == '&'.code -> {
                    i++
                    val to = nextWord()
                    if (!(to == "-" || (to.isNotEmpty() && to.all { it in '0'..'9' }))) only = false
                }
                else -> {
                    if (at(0) == '>'.code || at(0) == '|'.code) i++
                    if (nextWord() != "/dev/null") only = false
                }
            }
        }

        /** 换行以后：跳过这一行起了头的 heredoc 的正文，到只有结束的那个词的一行为止。 */
        private fun skipHeredocs() {
            val pending = ArrayList(heredocs)
            heredocs.clear()
            for ((end, dash) in pending) {
                while (true) {
                    if (i >= chars.size) return
                    var j = i
                    while (j < chars.size && chars[j] != '\n'.code) j++
                    var line = String(chars, i, j - i)
                    i = if (j < chars.size) j + 1 else j
                    line = line.removeSuffix("\r")
                    if (dash) line = line.trimStart('\t')
                    if (line == end) break
                }
            }
        }

        /** 一条简单命令读完了：看它是调用、不改东西的那几样，还是别的。 */
        private fun end() {
            if (words.isEmpty()) return
            val ws = ArrayList(words)
            words.clear()
            val first = ws[0]
            if (isBin(first) && ws.getOrNull(1) == "tool") {
                val name = ws.getOrNull(2).orEmpty()
                val query = name.isEmpty() || name.startsWith("-") || name in setOf("list", "search", "help") ||
                    ws.drop(3).any { it == "--help" || it == "-h" }
                if (query) only = false else calls++
                return
            }
            val quiet = first in QUIET || (first == "cat" && ws.size == 1)
            if (!quiet) only = false
        }
    }
}

/**
 * 外层 `shell` 那一步画成哪种样子（终端 `ui/timeline/inner.rs` 的 `Look`）：
 *
 * - [CALLS] 只调工具：命令只是在调 `litemiyu tool …`，核心也报了这么多次内层调用。这一步画成原生工具那样，一次调用一行，和原生的步同一列；
 *   点开时每一行下面接它自己的内容，命令原文放在最后一行，暗色、只写第一行。
 * - [MIXED] 混着别的命令：这一步照旧（短标题），下面接内层调用那几行（三步以内逐步写，多了收成一行「改了 N 个文件 · 调用了 M 次工具」）；
 *   点开时命令、输出和内层调用（连同差异）在同一块里。
 * - [PLAIN] 没有内层调用的命令（和不是命令的步）照原来画。
 */
enum class InnerLook {
    PLAIN, CALLS, MIXED;

    companion object {
        /** 混着别的命令时，收着最多逐步写几步；多了收成一行（终端 `LISTED`）。 */
        const val LISTED = 3

        /**
         * 只调工具要几样都对上（终端 `look`）：命令的结构只是在调 `litemiyu tool`；做完了的，核心报的内层调用正好是命令里调的次数（少了的，
         * 是有的调用没走到会话，它们的输出只在命令的输出里），还在跑的不多于它；外层出错时内层也有出错的；不是放到后台的命令。
         */
        fun of(outer: Step): InnerLook {
            if (outer.kind != StepKind.COMMAND || outer.preparing) return PLAIN
            val shape = ToolCalls.shape(outer.command.orEmpty())
            val busy = outer.unfinished()
            val made = outer.inner.map { it.id }.distinct().size
            val counted = if (busy) made <= shape.calls else made == shape.calls
            val blamed = !StepLines.failed(outer) || outer.inner.any(StepLines::failed)
            return when {
                shape.only && counted && blamed && !outer.background -> CALLS
                outer.inner.isNotEmpty() || (busy && shape.calls > 0) -> MIXED
                else -> PLAIN
            }
        }

        /** 只调工具的命令收着时最多写几行，多了的收成一行（终端 `timeline.json` 的 `preview_rows`）。 */
        const val PREVIEW_ROWS = 10

        /**
         * 内层调用画成的几行：做成了、改了几个文件的补丁照文件拆成一个文件一行（终端 `transcript/inner.rs` 的 `split`，名字写「编辑」），
         * 一个文件的几块对比归在那一行里；别的一次调用一行。拆出来的编号是原来的加 `#<k>`。
         */
        fun rows(inner: List<Step>): List<Step> = inner.flatMap { s ->
            val files = s.diffs.groupBy { it.path }
            if (s.tool != PATCH || StepLines.failed(s) || files.size < 2) listOf(s)
            else files.entries.mapIndexed { k, (path, diffs) -> s.copy(id = "${s.id}#$k", path = path, diffs = diffs) }
        }

        private const val PATCH = "apply_patch"

        /** 收成一行时的两个数：改了几个文件（做成了的编辑，照路径数），调用了几次。 */
        fun folded(inner: List<Step>): Pair<Int, Int> {
            val files = inner.filter { it.kind == StepKind.EDIT && !StepLines.failed(it) }
                .flatMap { s -> s.diffs.map { it.path }.ifEmpty { listOfNotNull(s.path) } }
                .distinct().size
            return files to inner.map { it.id }.distinct().size
        }
    }
}
