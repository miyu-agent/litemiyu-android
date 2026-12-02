package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.acp.SessionInfo
import java.io.File

/**
 * 文件夹选择页的规则（只用 java.io，JVM 单元测试测它）：列哪些文件夹、能不能往上一级、新文件夹的名字行不行、
 * 最近用过的目录。
 */
object Folders {
    /** 最近用过的目录最多列几个。 */
    const val RECENT = 5

    /** [dir] 下面的文件夹（不列文件、不列点开头的隐藏文件夹），按名字排、不分大小写。读不了时交回 null。 */
    fun list(dir: File): List<File>? =
        dir.listFiles()
            ?.filter { it.isDirectory && !it.name.startsWith(".") }
            ?.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })

    /**
     * 上一级：到了 [root]（共享存储的根）就不再往上；根以外的目录（例如应用私有的）往上到读不了的那一级为止。
     * 不能往上时交回 null。
     */
    fun up(dir: File, root: File?): File? {
        if (root != null && dir.path == root.path) return null
        val parent = dir.parentFile ?: return null
        if (root != null && dir.path.startsWith(root.path + "/")) return parent
        return parent.takeIf { it.listFiles() != null }
    }

    /** 新文件夹的名字有什么问题；没问题交回 null。 */
    fun nameProblem(name: String): NameProblem? = when {
        name.isBlank() -> NameProblem.EMPTY
        name == "." || name == ".." || '/' in name || '\u0000' in name -> NameProblem.INVALID
        name.toByteArray(Charsets.UTF_8).size > 255 -> NameProblem.TOO_LONG
        else -> null
    }

    /**
     * 最近用过的工作目录：会话列表里的目录，按最后活动的时间从新到旧，去掉重复的、空的、已经不在的，最多 [RECENT] 个。
     * [exists] 判断目录还在不在（测试里换掉）。
     */
    fun recent(sessions: List<SessionInfo>, exists: (String) -> Boolean = { File(it).isDirectory }): List<String> =
        sessions.sortedByDescending { Times.parse(it.updatedAt) ?: Long.MIN_VALUE }
            .map { it.cwd }
            .filter { it.isNotEmpty() }
            .distinct()
            .filter(exists)
            .take(RECENT)

    enum class NameProblem { EMPTY, INVALID, TOO_LONG }
}
