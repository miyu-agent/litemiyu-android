package io.github.miyu_agent.litemiyu.acp

import java.io.IOException
import java.io.InputStream

/**
 * 从字节流里按 `\n` 切行，整行到齐以后再按 UTF-8 解码（UTF-8 的多字节字符里不会出现 0x0A，所以切在哪里都不会切坏一个字）。
 * 行尾的 `\r` 去掉。坏掉的 UTF-8 换成 U+FFFD，不抛异常。
 *
 * 一行超过 [maxBytes] 时不再往内存里攒，读到这一行的换行符为止都丢掉，然后抛 [LineTooLongException]；下一次调用从下一行
 * 接着读。读过一行很长的以后，攒行的缓冲缩回去，不一直占着。
 *
 * 不是线程安全的：只能由一条线程读。
 */
class LineReader(private val input: InputStream, val maxBytes: Int = DEFAULT_MAX_LINE_BYTES) {
    private val chunk = ByteArray(CHUNK)
    private var pos = 0
    private var end = 0
    private var line = ByteArray(INITIAL_LINE)
    private var length = 0
    private var eof = false

    init {
        require(maxBytes > 0) { "maxBytes must be positive" }
    }

    /** 下一行；读到头返回 null（最后一行没有换行符的照样交出来）。 */
    @Throws(IOException::class)
    fun readLine(): String? {
        length = 0
        var dropped = 0L
        var any = false
        while (true) {
            if (pos == end) {
                if (eof || !fill()) {
                    if (dropped > 0) throw LineTooLongException(dropped, maxBytes)
                    return if (any) finish() else null
                }
            }
            any = true
            var i = pos
            while (i < end && chunk[i] != NEWLINE) i++
            val n = i - pos
            if (dropped > 0 || length.toLong() + n > maxBytes) {
                dropped += length + n
                length = 0
            } else {
                append(pos, n)
            }
            if (i < end) {
                pos = i + 1
                if (dropped > 0) {
                    shrink()
                    throw LineTooLongException(dropped, maxBytes)
                }
                return finish()
            }
            pos = end
        }
    }

    private fun fill(): Boolean {
        val n = input.read(chunk)
        if (n <= 0) {
            eof = true
            pos = 0
            end = 0
            return false
        }
        pos = 0
        end = n
        return true
    }

    private fun append(from: Int, n: Int) {
        if (n == 0) return
        if (length + n > line.size) {
            var size = line.size
            while (size < length + n) size = if (size > Int.MAX_VALUE / 2) Int.MAX_VALUE else size * 2
            line = line.copyOf(size)
        }
        System.arraycopy(chunk, from, line, length, n)
        length += n
    }

    private fun finish(): String {
        var n = length
        if (n > 0 && line[n - 1] == CR) n--
        val text = String(line, 0, n, Charsets.UTF_8)
        length = 0
        shrink()
        return text
    }

    private fun shrink() {
        if (line.size > KEEP) line = ByteArray(INITIAL_LINE)
    }

    companion object {
        /** 默认一行最长 64 MiB：工具的输出可能上 MB，再长的当作坏行。 */
        const val DEFAULT_MAX_LINE_BYTES = 64 * 1024 * 1024
        private const val CHUNK = 64 * 1024
        private const val INITIAL_LINE = 8 * 1024
        private const val KEEP = 1024 * 1024
        private const val NEWLINE = '\n'.code.toByte()
        private const val CR = '\r'.code.toByte()
    }
}
