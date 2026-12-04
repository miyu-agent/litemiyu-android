package io.github.miyu_agent.litemiyu.linux

import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import java.io.File
import java.io.IOException

/** 设备上的 [LinuxFs]：直接调系统调用（`android.system.Os`，API 21 起就有）。 */
object AndroidFs : LinuxFs {
    override fun isSymlink(file: File): Boolean = try {
        OsConstants.S_ISLNK(Os.lstat(file.path).st_mode)
    } catch (_: ErrnoException) {
        false
    }

    override fun symlink(target: String, link: File) = call("symlink ${link.path}") { Os.symlink(target, link.path) }

    override fun hardlink(existing: File, link: File): Boolean = try {
        Os.link(existing.path, link.path)
        true
    } catch (e: ErrnoException) {
        // 应用的数据目录里建硬链接常被 SELinux 拦下（EACCES、EPERM），跨文件系统是 EXDEV：这些都改成拷一份。
        // 空间不够之类的错拷的时候照样会碰上，由拷的那一步报。
        if (e.errno == OsConstants.EACCES || e.errno == OsConstants.EPERM || e.errno == OsConstants.EXDEV ||
            e.errno == OsConstants.EMLINK || e.errno == OsConstants.ENOTSUP
        ) {
            false
        } else {
            throw IOException("link ${link.path}: ${e.message}", e)
        }
    }

    override fun chmod(file: File, mode: Int) = call("chmod ${file.path}") { Os.chmod(file.path, mode and 0xfff) }

    override fun readlink(link: File): String {
        try {
            return Os.readlink(link.path)
        } catch (e: ErrnoException) {
            throw IOException("readlink ${link.path}: ${e.message}", e)
        }
    }

    override fun stat(file: File): FileStat? = try {
        val s = Os.lstat(file.path)
        FileStat(s.st_blocks, s.st_dev, s.st_ino, s.st_nlink, OsConstants.S_ISDIR(s.st_mode), OsConstants.S_ISLNK(s.st_mode))
    } catch (_: ErrnoException) {
        null
    }

    private inline fun call(what: String, block: () -> Unit) {
        try {
            block()
        } catch (e: ErrnoException) {
            // ErrnoException 的消息里带 errno 的名字（例如 ENOSPC），安装器靠它认出「空间不够」。
            throw IOException("$what: ${e.message}", e)
        }
    }
}
