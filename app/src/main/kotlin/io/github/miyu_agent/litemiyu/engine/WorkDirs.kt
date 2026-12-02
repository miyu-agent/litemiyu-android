package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.CorePaths
import java.io.File

/**
 * 会话用哪个目录，只在这里定（项目主人定的，docs/02 第六节）：有文件权限时，新会话默认在共享存储下的 `LiteMiyu`
 * 文件夹里（没有就建）；没有权限、共享存储取不到、建不了这个文件夹时，退回应用私有目录下的 `files/work`。
 * 交给核心的都是真实路径（[CorePaths.real]）。
 *
 * @param shared 有权限时共享存储的根（真实路径）；没有权限或者取不到时 null。每次开新会话时现问。
 */
class WorkDirs(private val paths: CorePaths, private val shared: () -> File? = { null }) {
    /** 没有文件权限时的工作目录：应用私有的 `files/work`。 */
    val privateDir: File get() = paths.work

    /** 新会话默认的工作目录（真实的绝对路径）。不存在时建好。 */
    fun defaultDir(): File {
        sharedDir()?.let { return it }
        val dir = paths.work
        if (!dir.isDirectory) dir.mkdirs()
        return dir
    }

    /** 共享存储下的 `LiteMiyu`（没有就建）；没有权限、建不了时 null。 */
    fun sharedDir(): File? {
        val root = shared() ?: return null
        val dir = File(root, FOLDER)
        return if (dir.isDirectory || dir.mkdirs()) dir else null
    }

    /** [path] 在应用的私有目录里（别的应用看不到，没有文件权限时只能在这里工作）。 */
    fun isPrivate(path: String): Boolean = path == paths.files.path || path.startsWith(paths.files.path + "/")

    /** 人填的工作目录换成真实路径（`/sdcard/…` 这类经过链接的也换掉）。 */
    fun resolve(path: String): String = CorePaths.real(path)

    companion object {
        /** 共享存储下默认的工作文件夹的名字。 */
        const val FOLDER = "LiteMiyu"
    }
}
