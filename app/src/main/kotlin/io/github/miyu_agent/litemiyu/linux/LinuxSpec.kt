package io.github.miyu_agent.litemiyu.linux

import java.io.File
import java.io.IOException

/**
 * 交给核心的「命令怎么进 Linux 环境」（h58/core-plan.md 的方案甲；docs/03 第八节）：两个应用自己的文件，放在 `<files>/linux/` 下，
 * 核心起的时候从环境变量 `LITEMIYU_LINUX_SPEC`、`LITEMIYU_LINUX_RUN` 拿到路径，每条命令读一次（关、换发行版不用重启核心）。
 *
 * `spec`：一行一项，制表符分隔。
 * ```
 * on                                  第一行：on 或 off（off、文件不在、读不懂的，核心照旧用 Android 的 sh）
 * id<TAB>ubuntu
 * name<TAB>Ubuntu 26.04.1             工具说明里写「命令在 Ubuntu 26.04.1 里跑」
 * argv<TAB>…/libproot.so<TAB>--kill-on-exit<TAB>…    PRoot 和它的参数，不带 -w 和命令（核心接 -w <工作目录> <shell> -c …）
 * env<TAB>PATH<TAB>/usr/local/sbin:…  核心 env_clear 以后给 PRoot 的环境变量（PRoot 交给里面的程序）；PROOT_LOADER、PROOT_TMP_DIR 也在这里
 * shell<TAB>/bin/bash                 进去以后用的 shell（没有 bash 的发行版是 /bin/sh：--noprofile 之类的参数只有 bash 认）
 * install<TAB>apt-get install -y      可选：装软件的命令开头，核心照它在系统提示里告诉模型用什么装（docs/01 第十六节）
 * ```
 * 核心自己给命令的 `TERM`、`NO_COLOR`、`PAGER`、`GIT_PAGER`、`GIT_TERMINAL_PROMPT` 会盖过 `env` 里同名的（[CORE_ENV]），这里不写。
 *
 * `run.sh`：`sh run.sh <命令…>` 在正在用的发行版里、当前目录下跑一条命令（没给命令时开 /bin/sh）。没有正在用的发行版时不存在。
 * 随应用带的技能（web）在系统缺 curl、awk 时经它进去跑；开关关着也能用（开关只管核心的命令默认进不进去）。
 */
object LinuxSpec {
    const val SPEC = "spec"
    const val RUN = "run.sh"
    const val ENV_SPEC = "LITEMIYU_LINUX_SPEC"
    const val ENV_RUN = "LITEMIYU_LINUX_RUN"

    /** 交给核心的环境变量（路径总是给；文件在不在由这一刻装没装决定）。 */
    fun environment(dir: File): Map<String, String> =
        mapOf(ENV_SPEC to File(dir, SPEC).path, ENV_RUN to File(dir, RUN).path)

    /** 一个发行版进去要的：[argv]（[ProotCommand.prefix]）、PRoot 外面的环境变量 [outside]、里面的 [inside]、[shell]。 */
    class Entry(
        val id: String,
        val name: String,
        val argv: List<String>,
        val outside: Map<String, String>,
        val inside: Map<String, String>,
        val shell: String,
        /** 装软件的命令开头（[installCommand]）；这种包管理器没定的是 null，不写这一行。 */
        val install: String? = null,
    )

    /** 核心自己给每条命令的环境变量（docs/01 第十六节第三条），规格里写了也会被盖过：不写。 */
    val CORE_ENV = setOf("TERM", "NO_COLOR", "PAGER", "GIT_PAGER", "GIT_TERMINAL_PROMPT")

    /** 规格里 `install` 那一行：apt 是 `apt-get install -y`，apk 是 `apk add`；别的不写。 */
    fun installCommand(packageManager: String): String? = when (packageManager) {
        "apt" -> "apt-get install -y"
        "apk" -> "apk add"
        else -> null
    }

    /** `spec` 的内容。[on]：开关开着并且有正在用的（[entry] 不是 null）。 */
    fun spec(on: Boolean, entry: Entry?): String {
        val out = StringBuilder()
        out.append(if (on && entry != null) "on" else "off").append('\n')
        if (entry == null) return out.toString()
        fun line(vararg cells: String) {
            for (c in cells) require('\t' !in c && '\n' !in c && '\r' !in c) { "spec cell has a tab or newline: $c" }
            out.append(cells.joinToString("\t")).append('\n')
        }
        line("id", entry.id)
        line("name", entry.name)
        line("argv", *entry.argv.toTypedArray())
        for ((k, v) in entry.outside + entry.inside) if (k !in CORE_ENV) line("env", k, v)
        line("shell", entry.shell)
        entry.install?.let { line("install", it) }
        return out.toString()
    }

    /** `run.sh` 的内容（Android 的 /system/bin/sh 跑）。 */
    fun runScript(entry: Entry): String {
        val prefix = entry.outside.entries.joinToString(" ") { "${it.key}=${quote(it.value)}" }
        val argv = entry.argv.joinToString(" ") { quote(it) }
        val inside = entry.inside.entries.joinToString(" ") { quote("${it.key}=${it.value}") }
        return buildString {
            append("#!/system/bin/sh\n")
            append("# Written by LiteMiyu: run one command in the Linux environment (${entry.name}).\n")
            append("# Usage: sh run.sh <command> [arguments...]; with no command it starts /bin/sh.\n")
            append("[ \$# -gt 0 ] || set -- /bin/sh\n")
            // 程序的路径里可能有「=」（nativeLibraryDir），所以用 shell 的「变量=值 命令」给环境变量，不经 env
            append("$prefix exec $argv -w \"\$PWD\" /usr/bin/env -i $inside \"\$@\"\n")
        }
    }

    /** 写两个文件（先写临时文件再改名）；没有正在用的时删掉 `run.sh`。 */
    @Throws(IOException::class)
    fun write(layout: LinuxLayout, on: Boolean, entry: Entry?) {
        if (!layout.dir.isDirectory && !layout.dir.mkdirs()) throw IOException("cannot create ${layout.dir.path}")
        val run = File(layout.dir, RUN)
        if (entry == null) run.delete() else layout.writeSmall(run, runScript(entry))
        layout.writeSmall(File(layout.dir, SPEC), spec(on, entry))
    }

    /** 单引号括起来（里面的单引号写成 '\''）。 */
    fun quote(s: String): String = "'" + s.replace("'", "'\\''") + "'"
}
