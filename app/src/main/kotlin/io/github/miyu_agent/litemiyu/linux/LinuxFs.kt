package io.github.miyu_agent.litemiyu.linux

import java.io.File
import java.io.IOException

/**
 * 「Linux 环境」用到的、`java.io.File` 做不了的文件系统操作。设备上是 [AndroidFs]（`android.system.Os`）；
 * 单元测试里另有一份用 `java.nio.file` 的（minSdk 24 的设备上没有 `java.nio.file`，所以正式代码不用它）。
 *
 * 这里的操作一律不跟符号链接：判断、删除、量大小时链接只当链接本身看待，不会经它走到根文件系统外面。
 */
interface LinuxFs {
    /** [file] 本身是不是符号链接（不跟链接）；不存在时是 false。 */
    fun isSymlink(file: File): Boolean

    /** 建符号链接 [link] → [target]（[target] 原样写进链接，不检查它指到哪里）。 */
    @Throws(IOException::class)
    fun symlink(target: String, link: File)

    /** 给 [existing] 建硬链接 [link]。文件系统或者系统不许时交回 false（调用的一方改成拷一份），别的错抛 [IOException]。 */
    @Throws(IOException::class)
    fun hardlink(existing: File, link: File): Boolean

    /** 设权限位（只用低 12 位）。 */
    @Throws(IOException::class)
    fun chmod(file: File, mode: Int)

    /** [link] 这个符号链接里写的目标。 */
    @Throws(IOException::class)
    fun readlink(link: File): String

    /** [file] 本身的几项（`lstat`，不跟符号链接）；不存在、读不了的是 null。 */
    fun stat(file: File): FileStat?
}

/**
 * `lstat` 里量占用要的几项：[blocks] 是占的 512 字节块数（`st_blocks`），[dev]、[ino] 认同一个文件（硬链接），[links] 是硬链接数，
 * [dir]、[symlink] 是不是目录、符号链接。
 */
class FileStat(val blocks: Long, val dev: Long, val ino: Long, val links: Long, val dir: Boolean, val symlink: Boolean)

/** [file] 在不在（符号链接本身在就算在，哪怕它指到的东西不在）。 */
internal fun LinuxFs.present(file: File): Boolean = isSymlink(file) || file.exists()
