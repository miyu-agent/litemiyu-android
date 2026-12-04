package io.github.miyu_agent.litemiyu.linux

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/** 解包的上限（防压缩炸弹）：条目数、解出来的总字节数。 */
class TarLimits(val maxEntries: Long, val maxBytes: Long) {
    companion object {
        /** 照表里「解开大约多大」定：字节数给四倍再加 64 MB 的余量，条目数按平均每个条目 256 字节算、至少两万个。 */
        fun forUnpacked(unpackedBytes: Long): TarLimits =
            TarLimits(maxEntries = maxOf(20_000L, unpackedBytes / 256), maxBytes = unpackedBytes * 4 + (64L shl 20))
    }
}

/** 解完的统计。[skipped] 是跳过的设备文件和 FIFO；[symlinkedLinks] 是建不了硬链接、改成相对符号链接的。 */
class TarStats(val entries: Long, val bytes: Long, val skipped: Long, val symlinkedLinks: Long)

/** 用户取消了。 */
class CancelledException : IOException("cancelled")

/**
 * 把 tar 流解进 [tree]。规矩：
 * - 路径经 [RootedTree]：绝对路径、`..`、路上有符号链接的条目让整次解包失败（根文件系统的包里不该有这样的条目，有就是包有问题）。
 * - 权限位照包里的，去掉 setuid、setgid、粘滞位；目录至少给自己 rwx（不然往里写不了、删不了）。
 * - 符号链接的目标原样写（绝对的也照写：在 PRoot 里它按根文件系统解释）；写东西时从不经过链接，所以链接指到哪里都逃不出去。
 * - 硬链接先试真的硬链接；系统不许时（设备上应用进程里 link() 一律被拒，API 37 模拟器实测）建一个指向第一份的相对路径的
 *   符号链接，和 PRoot 的 `--link2symlink` 一个效果。不拷：Ubuntu 26.04 的 coreutils 是一个多调用程序，一百多个命令都是它的
 *   硬链接，拷会多占几百 MB；多调用程序照 argv[0] 认命令，符号链接照样行。
 * - 设备文件、FIFO 跳过并计数（应用建不了，PRoot 里也用不着：`/dev` 是绑进去的）。
 * - 每个条目、每 64 KB 问一次 [cancelled]，并交一次 [progress]（条目数、字节数）。
 */
class TarExtractor(
    private val tree: RootedTree,
    private val fs: LinuxFs,
    private val limits: TarLimits,
    private val cancelled: () -> Boolean = { false },
    private val progress: (entries: Long, bytes: Long) -> Unit = { _, _ -> },
) {
    private var entries = 0L
    private var bytes = 0L
    private var skipped = 0L
    private var symlinked = 0L

    @Throws(IOException::class)
    fun extract(input: InputStream): TarStats {
        val reader = TarReader(input)
        while (true) {
            if (cancelled()) throw CancelledException()
            val entry = reader.next() ?: break
            entries++
            if (entries > limits.maxEntries) throw TarException("more than ${limits.maxEntries} entries")
            val path = RootedTree.normalize(entry.path) ?: throw UnsafePathException("unsafe path in archive: ${entry.path}")
            if (path.isEmpty()) {
                // 根目录本身（`./`）：不改根目录的权限。
                progress(entries, bytes)
                continue
            }
            val mode = entry.mode and 0x1ff // 去掉 setuid、setgid、粘滞位（07000）
            when (entry.type) {
                TarEntry.Type.DIRECTORY -> directory(path, mode)
                TarEntry.Type.FILE -> tree.prepare(path, keepDirectory = false).let { file ->
                    file.outputStream().use { copy(reader.data, it) }
                    fs.chmod(file, mode)
                }
                TarEntry.Type.SYMLINK -> {
                    if (entry.link.isEmpty() || entry.link.contains('\u0000')) throw TarException("bad symbolic link ${entry.path}")
                    fs.symlink(entry.link, tree.prepare(path, keepDirectory = false))
                }
                TarEntry.Type.HARDLINK -> hardlink(path, entry.link)
                TarEntry.Type.DEVICE, TarEntry.Type.FIFO -> skipped++
            }
            progress(entries, bytes)
        }
        return TarStats(entries, bytes, skipped, symlinked)
    }

    private fun directory(path: List<String>, mode: Int) {
        val dir = tree.prepare(path, keepDirectory = true)
        if (!dir.isDirectory && !dir.mkdir()) throw IOException("cannot create directory ${dir.path}")
        fs.chmod(dir, mode or 0x1c0) // 目录至少给自己 rwx
    }

    private fun hardlink(path: List<String>, rawTarget: String) {
        val target = RootedTree.normalize(rawTarget)?.takeIf { it.isNotEmpty() }
            ?: throw UnsafePathException("unsafe hard link target in archive: $rawTarget")
        val source = sourceOf(target)
        if (target == path) return // 指向自己：文件已经在了
        val link = tree.prepare(path, keepDirectory = false)
        if (fs.hardlink(source, link)) return
        symlinked++
        fs.symlink(relative(path, target), link)
    }

    /** 硬链接指的那个文件：必须是包里前面已经解出来的，路上不许有符号链接，不许是目录。 */
    private fun sourceOf(target: List<String>): File {
        var file = tree.root
        for ((index, segment) in target.withIndex()) {
            file = File(file, segment)
            val last = index == target.size - 1
            if (!last && fs.isSymlink(file)) throw UnsafePathException("hard link target ${RootedTree.join(target)} goes through a symbolic link")
        }
        if (!fs.present(file)) throw TarException("hard link target ${RootedTree.join(target)} is not in the archive before the link")
        if (!fs.isSymlink(file) && file.isDirectory) throw TarException("hard link to directory ${RootedTree.join(target)}")
        return file
    }

    private fun copy(input: InputStream, output: OutputStream) {
        val buffer = ByteArray(CHUNK)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) return
            bytes += n
            if (bytes > limits.maxBytes) throw TarException("archive unpacks to more than ${limits.maxBytes} bytes")
            output.write(buffer, 0, n)
            if (cancelled()) throw CancelledException()
            progress(entries, bytes)
        }
    }

    companion object {
        private const val CHUNK = 64 * 1024

        /**
         * 从 [link] 所在的目录指到 [target] 的相对路径（两个都是相对根目录、[RootedTree.normalize] 过的段）。
         * 例如 `usr/bin/ls` → `usr/lib/cargo/bin/coreutils` 是 `../lib/cargo/bin/coreutils`。用相对路径，在 PRoot 里、在外面看都对。
         */
        fun relative(link: List<String>, target: List<String>): String {
            val from = link.dropLast(1)
            var common = 0
            while (common < from.size && common < target.size - 1 && from[common] == target[common]) common++
            return (List(from.size - common) { ".." } + target.drop(common)).joinToString("/")
        }
    }
}
