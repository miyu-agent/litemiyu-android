package io.github.miyu_agent.litemiyu.linux

import java.io.ByteArrayOutputStream
import java.util.zip.GZIPOutputStream

/**
 * 测试里造 tar 包：ustar（可带 prefix）、GNU 的头（magic `ustar  `）、GNU 长名、pax，以及故意写坏的头。
 * 头的布局照 POSIX ustar：name 0、mode 100、uid 108、gid 116、size 124、mtime 136、chksum 148、typeflag 156、linkname 157、
 * magic 257、version 263、uname 265、gname 297、devmajor 329、devminor 337、prefix 345。
 */
class TarWriter {
    private val out = ByteArrayOutputStream()

    fun file(name: String, content: ByteArray, mode: Int = 0x1a4, flag: Char = '0'): TarWriter {
        header(name, flag, content.size.toLong(), mode = mode)
        data(content)
        return this
    }

    fun file(name: String, text: String, mode: Int = 0x1a4): TarWriter = file(name, text.toByteArray(Charsets.UTF_8), mode)

    fun dir(name: String, mode: Int = 0x1ed): TarWriter = header(name, '5', 0, mode = mode)

    fun symlink(name: String, target: String): TarWriter = header(name, '2', 0, link = target, mode = 0x1ff)

    fun hardlink(name: String, target: String, mode: Int = 0x1a4): TarWriter = header(name, '1', 0, link = target, mode = mode)

    /** GNU 长名：先一个 `L`（或 `K`）条目放全名，再写真正的条目（头里的名字截断）。 */
    fun gnuLong(flag: Char, value: String): TarWriter {
        val bytes = (value + "\u0000").toByteArray(Charsets.UTF_8)
        header("././@LongLink", flag, bytes.size.toLong(), gnu = true)
        data(bytes)
        return this
    }

    /** pax 头：`x` 只管下一个条目，`g` 管后面所有的。 */
    fun pax(records: Map<String, String>, global: Boolean = false): TarWriter {
        val body = ByteArrayOutputStream()
        for ((key, value) in records) body.write(paxRecord(key, value))
        val bytes = body.toByteArray()
        header("PaxHeaders/x", if (global) 'g' else 'x', bytes.size.toLong())
        data(bytes)
        return this
    }

    /**
     * 写一个头。[sizeField] 不是 null 时原样放进 size 格（测 base-256）；[badChecksum] 时校验和故意写错。
     * [gnu] 时 magic 写 GNU 的 `ustar  \0`（这时 prefix 不算数）。
     */
    fun header(
        name: String,
        flag: Char,
        size: Long,
        link: String = "",
        mode: Int = 0x1a4,
        prefix: String = "",
        gnu: Boolean = false,
        sizeField: ByteArray? = null,
        badChecksum: Boolean = false,
    ): TarWriter {
        val h = ByteArray(512)
        put(h, 0, 100, name.toByteArray(Charsets.UTF_8))
        put(h, 100, 8, octal(mode.toLong(), 8))
        put(h, 108, 8, octal(0, 8))
        put(h, 116, 8, octal(0, 8))
        put(h, 124, 12, sizeField ?: octal(size, 12))
        put(h, 136, 12, octal(1_700_000_000, 12))
        h[156] = flag.code.toByte()
        put(h, 157, 100, link.toByteArray(Charsets.UTF_8))
        if (gnu) {
            put(h, 257, 8, "ustar  \u0000".toByteArray(Charsets.US_ASCII))
        } else {
            put(h, 257, 6, "ustar\u0000".toByteArray(Charsets.US_ASCII))
            put(h, 263, 2, "00".toByteArray(Charsets.US_ASCII))
            put(h, 345, 155, prefix.toByteArray(Charsets.UTF_8))
        }
        put(h, 265, 32, "root".toByteArray(Charsets.US_ASCII))
        put(h, 297, 32, "root".toByteArray(Charsets.US_ASCII))
        for (i in 148 until 156) h[i] = ' '.code.toByte()
        var sum = h.sumOf { it.toInt() and 0xff }
        if (badChecksum) sum += 1
        put(h, 148, 8, "%06o\u0000 ".format(sum).toByteArray(Charsets.US_ASCII))
        out.write(h)
        return this
    }

    /** 条目的内容，补齐到 512 的倍数。 */
    fun data(bytes: ByteArray): TarWriter {
        out.write(bytes)
        val pad = (512 - bytes.size % 512) % 512
        out.write(ByteArray(pad))
        return this
    }

    /** 两个全零的块收尾，交回整个包。 */
    fun end(): ByteArray {
        out.write(ByteArray(1024))
        return out.toByteArray()
    }

    /** 不写结尾的全零块（测包在中间断掉）。 */
    fun raw(): ByteArray = out.toByteArray()

    companion object {
        fun octal(value: Long, width: Int): ByteArray =
            ("%0" + (width - 1) + "o").format(value).toByteArray(Charsets.US_ASCII) + byteArrayOf(0)

        /** GNU 的 base-256：第一个字节最高位是 1，其余是大端的数。 */
        fun base256(value: Long, width: Int = 12): ByteArray {
            val b = ByteArray(width)
            var v = value
            for (i in width - 1 downTo 1) {
                b[i] = (v and 0xff).toByte()
                v = v shr 8
            }
            b[0] = 0x80.toByte()
            return b
        }

        fun paxRecord(key: String, value: String): ByteArray {
            val body = " $key=$value\n".toByteArray(Charsets.UTF_8)
            var length = body.size + 1
            while ((length.toString().length + body.size) != length) length = length.toString().length + body.size
            return (length.toString().toByteArray(Charsets.US_ASCII) + body)
        }

        fun gzip(bytes: ByteArray): ByteArray {
            val out = ByteArrayOutputStream()
            GZIPOutputStream(out).use { it.write(bytes) }
            return out.toByteArray()
        }

        private fun put(h: ByteArray, offset: Int, length: Int, bytes: ByteArray) {
            require(bytes.size <= length) { "field too long" }
            System.arraycopy(bytes, 0, h, offset, bytes.size)
        }
    }
}
