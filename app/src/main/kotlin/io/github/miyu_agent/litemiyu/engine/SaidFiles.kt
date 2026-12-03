package io.github.miyu_agent.litemiyu.engine

/**
 * 重放的用户的话里拼进去的文件（纯函数）。发的时候文件是单独的块（[PromptBlocks]：带内容的 `resource`、只给路径的 `resource_link`），
 * 核心收进来时拼进那一句的字里（litemiyu2 `cli/acp/said.rs`：几块之间换行；`resource` 写成「路径、```、内容、```」，`resource_link`
 * 写成路径），重放时随字一起发（docs/01「载入旧会话时用户发过的图和文件」）。不拆开的话，载入以后那一句的气泡里是一大段路径和文件全文，
 * 和发的时候（文件的小条）不一样。
 *
 * 只认应用自己拷进去的文件：绝对路径、在 [folder]（工作目录下的「附件」）里；从第一个这样的行起，后面全是这样的块才拆，人自己打的字不动。
 */
/** 附件拷进工作目录下的这个文件夹（[io.github.miyu_agent.litemiyu.media.AttachRules.FOLDER] 就是它）。 */
const val ATTACH_FOLDER = "附件"

internal object SaidFiles {
    /** 拆成（字、文件）。[size] 照路径取文件现在的大小，不在了交回 -1。 */
    fun split(text: String, folder: String, size: (String) -> Long): Pair<String, List<SentFile>> {
        val lines = text.split('\n')
        val marker = "/$folder/"
        fun isFile(line: String) = line.startsWith("/") && line.contains(marker) && !line.substringAfter(marker).contains('/') &&
            line.substringAfter(marker).isNotEmpty()
        for (start in lines.indices) {
            if (!isFile(lines[start])) continue
            val files = parse(lines, start, ::isFile) ?: continue
            val said = lines.subList(0, start).joinToString("\n")
            return said to files.map { p -> SentFile(p.substringAfterLast('/'), p, size(p)) }
        }
        return text to emptyList()
    }

    /** 从 [start] 起是不是全是文件的块：路径一行，后面可以跟「```、内容、```」（收尾的 ``` 后面是结尾或者下一个文件）。 */
    private fun parse(lines: List<String>, start: Int, isFile: (String) -> Boolean): List<String>? {
        val out = ArrayList<String>()
        var i = start
        while (i < lines.size) {
            if (!isFile(lines[i])) return null
            out += lines[i]
            i++
            if (i < lines.size && lines[i] == FENCE) {
                // 内容里也可能有 ```：找一个后面是结尾或者下一个文件的
                var close = -1
                var j = i + 1
                while (j < lines.size) {
                    if (lines[j] == FENCE && (j == lines.size - 1 || isFile(lines[j + 1]))) {
                        close = j
                        break
                    }
                    j++
                }
                if (close < 0) return null
                i = close + 1
            }
        }
        return out
    }

    private const val FENCE = "```"
}
