package io.github.miyu_agent.litemiyu.engine

import java.io.File

/**
 * 新会话用哪个目录，只在这里定。现在是应用私有目录下的 `files/work`；以后换成共享存储下的 `LiteMiyu` 文件夹（项目主人
 * 定的默认，要「所有文件访问权限」，A5 做）只改这里。
 */
class WorkDirs(private val filesDir: File) {
    /** 新会话默认的工作目录（绝对路径）。不存在时建好。 */
    fun defaultDir(): File {
        val dir = File(filesDir, "work")
        if (!dir.isDirectory) dir.mkdirs()
        return dir
    }
}
