package io.github.miyu_agent.litemiyu.linux

/**
 * 装好发行版以后顺手装的那几样（Python、pip、venv、git，加上 curl 和根证书：git、pip 走 https 要根证书；随应用带的 web 技能在系统
 * 没有 curl 时进 Linux 环境里用 curl）：每种包管理器一段 shell，和读它输出的规矩。不碰 Android，JVM 测试守着。
 *
 * 只写了表里有的两种（apt：Ubuntu、Debian；apk：Alpine）。别的包管理器 [script] 交回 null，界面不给这一项。
 */
object ToolsScript {
    /** 装哪几样（apt 的包名；apk 的照 [APK_PACKAGES]）。不装「推荐」的包：python3-pip 推荐整套编译器，多占几百 MB。 */
    val APT_PACKAGES = listOf("python3", "python3-pip", "python3-venv", "git", "curl", "ca-certificates")
    val APK_PACKAGES = listOf("python3", "py3-pip", "git", "curl", "ca-certificates")

    /**
     * 在根文件系统里用 `/bin/sh -c` 跑的那一段。apt：先 `dpkg --configure -a`（上次装到一半被打断时 dpkg 停在半截，不先收拾
     * apt-get 会拒绝再装）；`APT::Status-Fd=1` 让 apt 往标准输出写「dlstatus:」「pmstatus:」带百分比的行（[parse] 读）。
     */
    fun script(packageManager: String): String? = when (packageManager) {
        "apt" -> listOf(
            "export DEBIAN_FRONTEND=noninteractive",
            "dpkg --configure -a",
            "echo '$MARK_INDEX'",
            "apt-get -o APT::Status-Fd=1 update",
            "echo '$MARK_INSTALL'",
            // 装到配置那一步出错时再让 dpkg 配一遍：模拟器上应用在后台时 Debian 的 ca-certificates 配置脚本写标准输出得到 EIO
            // （原因没查清，h64 笔记），回到前台用 dpkg --configure -a 能配好
            "(apt-get -o APT::Status-Fd=1 -o Dpkg::Use-Pty=0 install -y --no-install-recommends " + APT_PACKAGES.joinToString(" ") +
                " || dpkg --configure -a)",
            // 下好的 .deb 装完就没用了（Ubuntu 的根文件系统不像 Debian 的镜像那样自己删）
            "apt-get clean",
        ).joinToString(" && ")
        "apk" -> listOf(
            "echo '$MARK_INDEX'",
            "apk update",
            "echo '$MARK_INSTALL'",
            "apk add --no-progress " + APK_PACKAGES.joinToString(" "),
        ).joinToString(" && ")
        else -> null
    }

    /** 装好了没有：根文件系统里这几个程序都在（相对根目录的路径；可能是符号链接），并且 dpkg 没有停在半截（[dpkgUnfinished]）。 */
    val PROGRAMS = listOf("usr/bin/python3", "usr/bin/git")

    /** dpkg 的状态文件里有没配好的包（解开了没配、配到一半）：程序在，但装没完成，「装 Python 和 git」还要给。 */
    fun dpkgUnfinished(status: String): Boolean =
        status.lineSequence().any { it.startsWith("Status: ") && (it.endsWith(" half-configured") || it.endsWith(" unpacked") || it.endsWith(" half-installed")) }

    /** dpkg 状态文件在根文件系统里的位置。 */
    const val DPKG_STATUS = "var/lib/dpkg/status"

    const val MARK_INDEX = "@@litemiyu:index"
    const val MARK_INSTALL = "@@litemiyu:install"

    /** 读到一行以后的样子：在哪一段、这一段的进度（0～1，不知道的是 null）、给人看的一行（null 的不换）。 */
    data class Step(val stage: ToolsStage, val fraction: Float?, val line: String?)

    /**
     * 读输出的一行，交回这一行以后的样子（[now] 是读这一行以前的）。apt 的「dlstatus:」是下载的百分比、「pmstatus:」是装的百分比；
     * apk 的「(3/25) Installing …」是第几个、一共几个。别的行只换给人看的那一行（去掉空行和太长的尾巴）。
     */
    fun parse(now: Step, raw: String): Step {
        val line = raw.trimEnd('\r', '\n')
        if (line == MARK_INDEX) return Step(ToolsStage.INDEX, null, null)
        if (line == MARK_INSTALL) return Step(ToolsStage.DOWNLOAD, null, null)
        if (line.startsWith("dlstatus:") || line.startsWith("pmstatus:")) {
            // dlstatus:<编号>:<百分比>:<说明>、pmstatus:<包>:<百分比>:<说明>
            val parts = line.split(':', limit = 4)
            val percent = parts.getOrNull(2)?.toFloatOrNull()
            val text = parts.getOrNull(3)?.takeIf { it.isNotBlank() }?.let(::clip)
            if (now.stage == ToolsStage.INDEX) return now.copy(line = text ?: now.line)
            val stage = if (line.startsWith("pm")) ToolsStage.INSTALL else ToolsStage.DOWNLOAD
            // 下载完了 apt 才开始装：已经在装的不退回去
            if (stage == ToolsStage.DOWNLOAD && now.stage == ToolsStage.INSTALL) return now
            return Step(stage, percent?.let { (it / 100f).coerceIn(0f, 1f) }, text ?: now.line)
        }
        APK_STEP.find(line)?.let { m ->
            val k = m.groupValues[1].toInt()
            val n = m.groupValues[2].toInt()
            if (n > 0) return Step(ToolsStage.INSTALL, (k.toFloat() / n).coerceIn(0f, 1f), clip(line.trim()))
        }
        val text = line.trim()
        if (text.isEmpty()) return now
        return now.copy(line = clip(text))
    }

    /** 失败的原因：照输出里认得出的几句话；认不出的算 [ToolsFailure.FAILED]（细节是最后几行）。 */
    fun classify(output: List<String>): ToolsFailure {
        val all = output.joinToString("\n")
        if (NO_SPACE.any { all.contains(it, ignoreCase = true) }) return ToolsFailure.NO_SPACE
        if (NETWORK.any { all.contains(it, ignoreCase = true) }) return ToolsFailure.NETWORK
        return ToolsFailure.FAILED
    }

    private val APK_STEP = Regex("""^\(\s*(\d+)/(\d+)\)\s""")
    private val NO_SPACE = listOf("No space left on device", "You don't have enough free space")
    private val NETWORK = listOf(
        "Temporary failure resolving", "Could not resolve", "Failed to fetch", "Network is unreachable",
        "Connection timed out", "Unable to connect", "network error", "DNS lookup error", "temporary error",
        "Unable to locate package",
    )

    /** 太长的截短：不从一个表情（代理对）中间截开。 */
    private fun clip(s: String): String {
        if (s.length <= MAX_LINE) return s
        var cut = MAX_LINE - 1
        if (Character.isHighSurrogate(s[cut - 1])) cut--
        return s.take(cut) + "…"
    }

    private const val MAX_LINE = 200
}

/** 装 Python 和 git 走到哪一段。 */
enum class ToolsStage {
    /** 更新软件列表（apt-get update、apk update）：没有百分比。 */
    INDEX,
    /** 下载软件包。 */
    DOWNLOAD,
    /** 装软件包。 */
    INSTALL,
}

/** 装 Python 和 git 没成的原因。 */
enum class ToolsFailure {
    NETWORK,
    NO_SPACE,
    /** 包管理器报错（细节是输出的最后几行）。 */
    FAILED,
    CANCELLED,
    /** 这个发行版的包管理器这一版不会装。 */
    UNSUPPORTED,
}
