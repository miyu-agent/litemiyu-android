package io.github.miyu_agent.litemiyu.linux

import java.io.EOFException
import java.io.IOException
import java.io.InputStream

/** tar 包本身坏了、或者用了不支持的写法。 */
class TarException(message: String) : IOException(message)

/** tar 里的一个条目。[path]、[link] 是包里原样写的（还没经过 [RootedTree.normalize]）。 */
class TarEntry(val type: Type, val path: String, val link: String, val mode: Int, val size: Long) {
    enum class Type { FILE, DIRECTORY, SYMLINK, HARDLINK, DEVICE, FIFO }
}

/**
 * 流式读 tar：一个条目一个条目往下读，不回头、不整包读进内存。
 *
 * 认的写法：ustar（带 `prefix` 的长路径）、GNU 的长名（`L` 长路径、`K` 长链接目标）、pax（`x` 只管下一个条目、`g` 管后面所有条目，
 * 认其中的 `path`、`linkpath`、`size`，别的键不管）。大小认八进制和 GNU 的 base-256。
 * 条目类型：普通文件（`0`、空、`7`）、目录、符号链接、硬链接、字符和块设备、FIFO；别的类型（例如稀疏文件 `S`）算包坏了：
 * 照普通文件解会解出错的内容，不如明着失败。
 *
 * [next] 交回下一个条目，读到包尾交回 null；[data] 是当前条目的内容（只有普通文件有），没读完的下一次 [next] 时跳过。
 */
class TarReader(private val input: InputStream, private val maxMetaBytes: Int = MAX_META_BYTES) {
    private val block = ByteArray(BLOCK)
    private var remaining = 0L
    private var padding = 0L
    private val global = HashMap<String, String>()

    /** 当前条目的内容；读到条目的末尾就是文件尾。 */
    val data: InputStream = object : InputStream() {
        override fun read(): Int {
            val one = ByteArray(1)
            return if (read(one, 0, 1) == 1) one[0].toInt() and 0xff else -1
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (remaining <= 0) return -1
            val n = input.read(b, off, minOf(len.toLong(), remaining).toInt())
            if (n < 0) throw EOFException("tar ends in the middle of an entry")
            remaining -= n
            return n
        }
    }

    @Throws(IOException::class)
    fun next(): TarEntry? {
        skip(remaining + padding)
        remaining = 0
        padding = 0
        var longPath: String? = null
        var longLink: String? = null
        var local: Map<String, String> = emptyMap()
        while (true) {
            if (!readBlock()) return null
            if (block.all { it.toInt() == 0 }) return null // 包尾是两个全零的块，读到第一个就算完
            checkSum()
            val flag = block[156].toInt().toChar()
            val size = number(124, 12)
            if (size < 0) throw TarException("negative entry size")
            when (flag) {
                'L', 'K', 'x', 'g' -> {
                    if (size > maxMetaBytes) throw TarException("metadata entry of $size bytes is too large")
                    val bytes = readMeta(size.toInt())
                    when (flag) {
                        'L' -> longPath = cString(bytes, 0, bytes.size)
                        'K' -> longLink = cString(bytes, 0, bytes.size)
                        'x' -> local = pax(bytes)
                        else -> global.putAll(pax(bytes))
                    }
                    continue
                }
            }
            val type = when (flag) {
                '0', '\u0000', '7' -> TarEntry.Type.FILE
                '1' -> TarEntry.Type.HARDLINK
                '2' -> TarEntry.Type.SYMLINK
                '3', '4' -> TarEntry.Type.DEVICE
                '5' -> TarEntry.Type.DIRECTORY
                '6' -> TarEntry.Type.FIFO
                else -> throw TarException("unsupported tar entry type '$flag'")
            }
            val path = local["path"] ?: longPath ?: global["path"] ?: headerPath()
            val link = local["linkpath"] ?: longLink ?: global["linkpath"] ?: cString(block, 157, 100)
            val realSize = (local["size"] ?: global["size"])?.let { text ->
                text.toLongOrNull()?.takeIf { it >= 0 } ?: throw TarException("bad pax size: $text")
            } ?: size
            // 只有普通文件带内容；别的类型照规矩大小是 0，写了大小的也照大小跳过。
            remaining = realSize
            padding = pad(realSize)
            val mode = number(100, 8).toInt() and 0xfff
            return TarEntry(type, path, link, mode, if (type == TarEntry.Type.FILE) realSize else 0)
        }
    }

    /** 读一个块；包在块的边界上结束时交回 false，在块中间断了算坏。 */
    private fun readBlock(): Boolean {
        var got = 0
        while (got < BLOCK) {
            val n = input.read(block, got, BLOCK - got)
            if (n < 0) {
                if (got == 0) return false
                throw EOFException("tar ends in the middle of a header")
            }
            got += n
        }
        return true
    }

    private fun readMeta(size: Int): ByteArray {
        val bytes = ByteArray(size)
        var got = 0
        while (got < size) {
            val n = input.read(bytes, got, size - got)
            if (n < 0) throw EOFException("tar ends in the middle of a metadata entry")
            got += n
        }
        skip(pad(size.toLong()))
        return bytes
    }

    private fun skip(count: Long) {
        var left = count
        val buffer = ByteArray(8192)
        while (left > 0) {
            val n = input.read(buffer, 0, minOf(left, buffer.size.toLong()).toInt())
            if (n < 0) throw EOFException("tar ends in the middle of an entry")
            left -= n
        }
    }

    /** 头里的校验和：校验和那 8 个字节当空格算，其余字节相加。有的老实现按有符号字节加，两种都认。 */
    private fun checkSum() {
        val stored = number(148, 8)
        var unsigned = 0L
        var signed = 0L
        for (i in 0 until BLOCK) {
            val b = if (i in 148 until 156) ' '.code.toByte() else block[i]
            unsigned += b.toInt() and 0xff
            signed += b.toInt()
        }
        if (stored != unsigned && stored != signed) throw TarException("bad tar header checksum")
    }

    /** ustar 的路径是 `prefix/name`；GNU 的头在 prefix 的位置放别的东西，所以只有 magic 是 `ustar\0` 时才认 prefix。 */
    private fun headerPath(): String {
        val name = cString(block, 0, 100)
        val ustar = block[257] == 'u'.code.toByte() && cString(block, 257, 6) == "ustar" && block[262].toInt() == 0
        if (!ustar) return name
        val prefix = cString(block, 345, 155)
        return if (prefix.isEmpty()) name else "$prefix/$name"
    }

    /** 数字格：八进制（前后可有空格、NUL），或者 GNU 的 base-256（第一个字节最高位是 1）。 */
    private fun number(offset: Int, length: Int): Long {
        val first = block[offset].toInt() and 0xff
        if ((first and 0x80) != 0) {
            if ((first and 0x40) != 0) throw TarException("negative number in tar header")
            var value = (first and 0x3f).toLong()
            for (i in offset + 1 until offset + length) {
                if (value > (Long.MAX_VALUE shr 8)) throw TarException("number in tar header is too large")
                value = (value shl 8) or (block[i].toLong() and 0xff)
            }
            return value
        }
        val text = String(block, offset, length, Charsets.US_ASCII).trim { it == ' ' || it == '\u0000' }
        if (text.isEmpty()) return 0
        return text.toLongOrNull(8) ?: throw TarException("bad number in tar header: $text")
    }

    /** pax 的记录：`<长度> <键>=<值>\n`，长度是整条记录的字节数（含长度本身和换行）。 */
    private fun pax(bytes: ByteArray): Map<String, String> {
        val out = HashMap<String, String>()
        var at = 0
        while (at < bytes.size) {
            if (bytes[at].toInt() == 0) break
            var space = at
            while (space < bytes.size && bytes[space] != ' '.code.toByte()) space++
            val length = String(bytes, at, space - at, Charsets.US_ASCII).toIntOrNull()
            if (length == null || length <= space - at + 1 || at + length > bytes.size || bytes[at + length - 1] != '\n'.code.toByte()) {
                throw TarException("bad pax record")
            }
            val record = String(bytes, space + 1, at + length - space - 2, Charsets.UTF_8)
            val equals = record.indexOf('=')
            if (equals <= 0) throw TarException("bad pax record")
            out[record.substring(0, equals)] = record.substring(equals + 1)
            at += length
        }
        return out
    }

    companion object {
        const val BLOCK = 512
        /** 长名、pax 头最多多大（防止靠一个巨大的头吃光内存）。 */
        const val MAX_META_BYTES = 1 shl 20

        private fun pad(size: Long): Long = (BLOCK - size % BLOCK) % BLOCK

        /** 到第一个 NUL 为止的字符串，按 UTF-8 解。 */
        private fun cString(bytes: ByteArray, offset: Int, length: Int): String {
            var end = offset
            while (end < offset + length && bytes[end].toInt() != 0) end++
            return String(bytes, offset, end - offset, Charsets.UTF_8)
        }
    }
}
