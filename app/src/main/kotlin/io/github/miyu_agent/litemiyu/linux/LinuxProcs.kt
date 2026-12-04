package io.github.miyu_agent.litemiyu.linux

import java.io.File

/**
 * 某个发行版里现在有没有命令在跑：在 `/proc` 里找这个应用自己的 PRoot 进程（`argv[0]` 是 `libproot.so`、`-r` 后面是这个根文件系统），
 * 和它下面的整棵进程树。删之前看它（有在跑的不删，写明是哪几条、怎么停），「停止这些命令」也照它结束。
 *
 * 谁起的都算：核心的命令（核心接上以后）、装 Python 和 git、技能经 `run.sh` 进去的。应用只看得见自己（同一个 uid）的进程，正好。
 * 不碰 Android，读的目录可以换（单元测试给一个假的 `/proc`）。
 */
class LinuxProcs(private val proc: File = File("/proc")) {
    /** 一个在跑的：PRoot 的进程号 [pid]、里面跑的命令（给人看的一行）[label]、它下面所有进程的进程号 [tree]（含它自己）。 */
    data class Running(val pid: Int, val label: String, val tree: List<Int>)

    /** 根文件系统 [root]（真实路径）里在跑的。 */
    fun running(root: File): List<Running> {
        val all = snapshot()
        val parents = all.associate { it.pid to it.ppid }
        return all.filter { isProotFor(it.argv, root.path) }.map { p ->
            Running(p.pid, label(p.argv), descendants(p.pid, parents))
        }
    }

    private class Proc(val pid: Int, val ppid: Int, val argv: List<String>)

    private fun snapshot(): List<Proc> = (proc.listFiles() ?: emptyArray()).mapNotNull { dir ->
        val pid = dir.name.toIntOrNull() ?: return@mapNotNull null
        try {
            val argv = File(dir, "cmdline").readBytes().toString(Charsets.UTF_8).split('\u0000').dropLastWhile { it.isEmpty() }
            val ppid = parsePpid(File(dir, "stat").readText(Charsets.UTF_8)) ?: return@mapNotNull null
            Proc(pid, ppid, argv)
        } catch (_: Exception) {
            null // 刚退出的、读不了的
        }
    }

    companion object {
        /** `stat` 的第四项是父进程号；第二项（程序名）在括号里、可能带空格和括号，从最后一个「)」往后数。 */
        fun parsePpid(stat: String): Int? {
            val close = stat.lastIndexOf(')')
            if (close < 0) return null
            return stat.substring(close + 1).trim().split(' ').getOrNull(1)?.toIntOrNull()
        }

        /** 是不是进 [root] 的 PRoot：程序是 libproot.so，参数里有「-r <root>」或者「--rootfs=<root>」。 */
        fun isProotFor(argv: List<String>, root: String): Boolean {
            if (argv.isEmpty() || !argv[0].endsWith("/libproot.so")) return false
            for (k in argv.indices) {
                val a = argv[k]
                if ((a == "-r" || a == "--rootfs") && argv.getOrNull(k + 1) == root) return true
                if (a == "--rootfs=$root") return true
            }
            return false
        }

        /**
         * 给人看的一行：PRoot 后面真正的命令。`/usr/bin/env -i A=B …` 后面的、`sh -c '…'` 里的那一段；核心照规格起的
         * （`-w <目录> <shell> --noprofile --norc -c <脚本>`，命令原文在环境变量里）写 shell 的名字。最多 [MAX] 个字。
         */
        fun label(argv: List<String>): String {
            var k = 1
            // 跳过 PRoot 的选项：带值的几个吃掉下一个
            while (k < argv.size && argv[k].startsWith("-")) {
                k += if (argv[k] in WITH_VALUE) 2 else 1
            }
            var rest = argv.drop(k)
            if (rest.firstOrNull() == "/usr/bin/env") {
                rest = rest.drop(1).dropWhile { it.startsWith("-") }.dropWhile { '=' in it && !it.startsWith("/") }
            }
            val c = rest.indexOf("-c")
            val text = if (c >= 0 && c + 1 < rest.size && rest.first().endsWith("sh")) rest[c + 1] else rest.joinToString(" ")
            val one = text.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() } ?: rest.firstOrNull().orEmpty()
            return if (one.length <= MAX) one else one.take(MAX - 1) + "…"
        }

        /** [pid] 和它下面的所有进程（先子后父：结束时照这个先后）。 */
        fun descendants(pid: Int, parents: Map<Int, Int>): List<Int> {
            val children = parents.entries.groupBy({ it.value }, { it.key })
            val out = ArrayList<Int>()
            fun walk(p: Int, depth: Int) {
                if (depth > 64) return
                for (c in children[p].orEmpty()) if (c != p) walk(c, depth + 1)
                out += p
            }
            walk(pid, 0)
            return out
        }

        private val WITH_VALUE = setOf("-r", "-w", "-b", "--bind", "--rootfs", "--cwd", "-q", "-k", "-p")
        private const val MAX = 80
    }
}
