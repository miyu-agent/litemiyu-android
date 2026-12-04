package io.github.miyu_agent.litemiyu.linux

import java.io.File
import java.io.IOException

/** 往根文件系统里写东西时路径不合规矩（绝对路径、`..`、路上有符号链接、要换掉的是目录）。 */
class UnsafePathException(message: String) : IOException(message)

/**
 * 一棵以 [root] 为根的目录树，往里写东西只经这里，保证写不到树外面：
 *
 * - 相对路径先经 [normalize]：去掉开头的 `./`、空段和 `.` 段；绝对路径、带 `..` 段的一律拒绝。
 * - 写之前从根往下走一遍路上的每一段：已经是符号链接的拒绝（否则经链接能写到根文件系统外面），不在的目录建上。
 * - 最后一段已经在、并且是文件或者符号链接的，先删掉再写（删符号链接只删链接本身）。
 */
class RootedTree(val root: File, private val fs: LinuxFs) {

    /**
     * 给 [path] 准备好上一级目录，交回最后一段的位置；最后一段原有的文件或者链接删掉（[keepDirectory] 时原有的目录留着，
     * 否则原有的目录算出错）。
     */
    @Throws(IOException::class)
    fun prepare(path: List<String>, keepDirectory: Boolean): File {
        require(path.isNotEmpty())
        var dir = root
        for (segment in path.dropLast(1)) {
            dir = File(dir, segment)
            if (fs.isSymlink(dir)) throw UnsafePathException("${join(path)}: ${segment} on the way is a symbolic link")
            if (dir.isDirectory) continue
            if (dir.exists()) throw UnsafePathException("${join(path)}: ${segment} on the way is not a directory")
            if (!dir.mkdir()) throw IOException("cannot create directory ${dir.path}")
            fs.chmod(dir, DEFAULT_DIR_MODE)
        }
        val target = File(dir, path.last())
        when {
            fs.isSymlink(target) -> if (!target.delete()) throw IOException("cannot replace ${target.path}")
            target.isDirectory -> if (!keepDirectory) throw UnsafePathException("${join(path)}: a directory is in the way")
            target.exists() -> if (!target.delete()) throw IOException("cannot replace ${target.path}")
        }
        return target
    }

    /** 写一个普通文件（[path] 已经 [normalize] 过）。 */
    @Throws(IOException::class)
    fun writeFile(path: List<String>, bytes: ByteArray, mode: Int) {
        val file = prepare(path, keepDirectory = false)
        file.outputStream().use { it.write(bytes) }
        fs.chmod(file, mode)
    }

    companion object {
        const val DEFAULT_DIR_MODE = 0x1ed // 0755

        /** 把 tar 里、表里写的路径切成段；不许的交回 null。根目录本身（`./`、`.`）交回空列表。 */
        fun normalize(raw: String): List<String>? {
            if (raw.startsWith("/") || raw.contains('\u0000')) return null
            val segments = raw.split('/').filter { it.isNotEmpty() && it != "." }
            if (segments.any { it == ".." }) return null
            return segments
        }

        fun join(path: List<String>): String = path.joinToString("/")
    }
}

/** 删掉 [file]（目录连里面的一起删）。不跟符号链接：链接只删链接本身。删不掉时抛 [IOException]。 */
@Throws(IOException::class)
fun LinuxFs.deleteTree(file: File) {
    if (!isSymlink(file) && file.isDirectory) {
        // 目录没有自己的写权限时删不了里面的东西，先给上。
        if (!file.canWrite() || !file.canExecute()) chmod(file, 0x1c0) // 0700
        for (child in file.listFiles() ?: emptyArray()) deleteTree(child)
    }
    if (!file.delete() && present(file)) throw IOException("cannot delete ${file.path}")
}

/** [file] 里的文件一共多大：走一遍目录树加普通文件的大小；不跟符号链接（链接本身不算），硬链接按几份算几份。 */
fun LinuxFs.treeBytes(file: File): Long {
    if (isSymlink(file)) return 0
    if (file.isDirectory) return (file.listFiles() ?: emptyArray()).sumOf { treeBytes(it) }
    return if (file.isFile) file.length() else 0
}

/**
 * [file] 在磁盘上实际占多少字节（同 `du -s --block-size=1`）：走一遍目录树，每一项（文件、目录、符号链接本身）照 `lstat` 的占的块数加；
 * 不跟符号链接；硬链接（链接数大于 1 的同一个 dev、ino）只算第一次。比文件大小之和多出来的是块的零头、目录本身、
 * 很多小文件（一个 100 字节的文件也占一整块）：Ubuntu 加 Python、git 文件大小之和 277 MB，实际占 353 MB（h64 实测）。
 * 用的是一个栈，不递归（几万层的目录不会撑爆栈）。
 */
fun LinuxFs.diskBytes(file: File): Long {
    val seen = HashSet<Pair<Long, Long>>()
    val stack = ArrayDeque<File>()
    stack.addLast(file)
    var total = 0L
    while (stack.isNotEmpty()) {
        val f = stack.removeLast()
        val s = stat(f) ?: continue
        if (s.links > 1 && !s.dir && !seen.add(s.dev to s.ino)) continue
        total += s.blocks * 512
        if (s.dir && !s.symlink) f.listFiles()?.let { for (c in it) stack.addLast(c) }
    }
    return total
}
