package io.github.miyu_agent.litemiyu.linux

import java.io.File
import java.io.IOException

/** 表里一项现在的状态。 */
sealed class DistroStatus {
    object NotInstalled : DistroStatus()

    /** 下载了一部分：`.part` 里已经有 [bytes] 字节（一共 [total]）。 */
    class Partial(val bytes: Long, val total: Long) : DistroStatus()

    /** 装好了：[bytes] 是根文件系统现在实际占多少（走一遍目录树量的占的块，[diskBytes]）。 */
    class Ready(val installed: Installed, val bytes: Long) : DistroStatus()
}

class DistroState(val distro: Distro, val status: DistroStatus, val active: Boolean)

/**
 * 管理装好的发行版：列出表里每一项和状态、删、正在用的是哪一个。不依赖界面；量大小、删都要走目录树，在后台线程上调。
 */
class LinuxStore(
    private val layout: LinuxLayout,
    private val table: DistroTable,
    private val fs: LinuxFs,
    private val now: () -> Long = System::currentTimeMillis,
) {
    /** 表里的每一项，照表里的先后。顺手把上次删到一半的删完。 */
    fun list(): List<DistroState> {
        for (trash in layout.trashes()) {
            try {
                fs.deleteTree(trash)
            } catch (_: IOException) {
                // 删不掉的下次再试，不耽误列出来。
            }
        }
        val active = active()
        return table.distros.map { DistroState(it, status(it), it.id == active) }
    }

    fun status(distro: Distro): DistroStatus {
        val installed = installed(distro.id)
        if (installed != null) return DistroStatus.Ready(installed, fs.diskBytes(layout.root(distro.id)))
        // 只认这一版表里的包的半截（名字里带校验值）；按设备的 ABI 找不到时看有没有任何一个半截。
        val parts = layout.parts(distro.id)
        val part = parts.maxByOrNull { it.length() } ?: return DistroStatus.NotInstalled
        val total = distro.downloads.values.firstOrNull { layout.part(distro.id, it.sha256) == part }?.size ?: 0L
        return DistroStatus.Partial(part.length(), total)
    }

    /** 装好了的记录；没装、或者有目录没标记（没装完）的是 null。 */
    fun installed(id: String): Installed? = layout.readMarker(id)?.takeIf { !fs.isSymlink(layout.root(id)) && layout.root(id).isDirectory }

    /**
     * 删掉 [id] 的根文件系统和下了一半的包。先删标记、把目录改名成 `.trash-…`，再删（不跟符号链接）；删的是正在用的那个时清掉。
     * 删到一半出错抛 [IOException]，下次 [list] 时接着删。
     */
    @Throws(IOException::class)
    fun delete(id: String) {
        requireNotNull(table[id]) { "unknown distro $id" }
        if (active() == id) layout.active.delete()
        layout.marker(id).delete()
        for (part in layout.parts(id)) part.delete()
        for (dir in listOf(layout.root(id), layout.staging(id))) {
            if (!fs.present(dir)) continue
            val trash = layout.trash(id, now())
            var target = trash
            var n = 1
            while (fs.present(target)) target = File(trash.path + "-" + n++)
            if (!dir.renameTo(target)) throw IOException("cannot move ${dir.name} away")
            fs.deleteTree(target)
        }
    }

    /** 正在用的发行版的编号；没设、或者设的那个已经不在了时是 null。 */
    fun active(): String? {
        val file = layout.active
        if (!file.isFile) return null
        val id = try {
            file.readText(Charsets.UTF_8).trim()
        } catch (_: IOException) {
            return null
        }
        return id.takeIf { table[it] != null && installed(it) != null }
    }

    /** 设成正在用的；必须是装好了的。 */
    @Throws(IOException::class)
    fun setActive(id: String) {
        requireNotNull(table[id]) { "unknown distro $id" }
        require(installed(id) != null) { "$id is not installed" }
        if (!layout.dir.isDirectory && !layout.dir.mkdirs()) throw IOException("cannot create ${layout.dir.path}")
        layout.writeSmall(layout.active, "$id\n")
    }

    /** 不再用任何一个。 */
    fun clearActive() {
        layout.active.delete()
    }
}
