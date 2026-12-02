package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.CorePaths
import java.io.File

/**
 * 会话用哪个目录，只在这里定。现在是应用私有目录下的 `files/work`；以后换成共享存储下的 `LiteMiyu` 文件夹（项目主人
 * 定的默认，要「所有文件访问权限」，A5 做）只改这里。交给核心的都是真实路径（[CorePaths.real]）。
 */
class WorkDirs(private val paths: CorePaths) {
    /** 新会话默认的工作目录（真实的绝对路径）。不存在时建好。 */
    fun defaultDir(): File {
        val dir = paths.work
        if (!dir.isDirectory) dir.mkdirs()
        return dir
    }

    /** 人填的工作目录换成真实路径（`/sdcard/…` 这类经过链接的也换掉）。 */
    fun resolve(path: String): String = CorePaths.real(path)
}
