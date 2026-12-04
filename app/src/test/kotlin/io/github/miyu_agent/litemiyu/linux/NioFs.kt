package io.github.miyu_agent.litemiyu.linux

import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Paths
import java.nio.file.attribute.PosixFilePermission

/**
 * 单元测试用的 [LinuxFs]：`java.nio.file`。[hardlinks] 是 false 时假装系统不许建硬链接（设备上 SELinux 常这样），
 * 用来测「改成拷一份」。[modes] 记下每次 chmod 设的权限，测试里核对。
 */
class NioFs(private val hardlinks: Boolean = true) : LinuxFs {
    val modes = HashMap<String, Int>()

    override fun isSymlink(file: File): Boolean = Files.isSymbolicLink(file.toPath())

    override fun symlink(target: String, link: File) {
        Files.createSymbolicLink(link.toPath(), Paths.get(target))
    }

    override fun hardlink(existing: File, link: File): Boolean {
        if (!hardlinks) return false
        Files.createLink(link.toPath(), existing.toPath())
        return true
    }

    override fun chmod(file: File, mode: Int) {
        if (Files.isSymbolicLink(file.toPath())) throw IOException("chmod would follow the link ${file.path}")
        modes[file.path] = mode and 0xfff
        Files.setPosixFilePermissions(file.toPath(), permissions(mode))
    }

    override fun readlink(link: File): String = Files.readSymbolicLink(link.toPath()).toString()

    companion object {
        private val BITS = listOf(
            0x100 to PosixFilePermission.OWNER_READ, 0x80 to PosixFilePermission.OWNER_WRITE, 0x40 to PosixFilePermission.OWNER_EXECUTE,
            0x20 to PosixFilePermission.GROUP_READ, 0x10 to PosixFilePermission.GROUP_WRITE, 0x8 to PosixFilePermission.GROUP_EXECUTE,
            0x4 to PosixFilePermission.OTHERS_READ, 0x2 to PosixFilePermission.OTHERS_WRITE, 0x1 to PosixFilePermission.OTHERS_EXECUTE,
        )

        fun permissions(mode: Int): Set<PosixFilePermission> = BITS.filter { (mode and it.first) != 0 }.map { it.second }.toSet()

        /** 文件现在的权限位（rwx 九位；测试里只读普通文件和目录）。 */
        fun modeOf(file: File): Int =
            Files.getPosixFilePermissions(file.toPath()).sumOf { p -> BITS.first { it.second == p }.first }
    }
}
