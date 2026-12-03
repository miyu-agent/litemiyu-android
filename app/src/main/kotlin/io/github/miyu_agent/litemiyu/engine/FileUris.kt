package io.github.miyu_agent.litemiyu.engine

import java.io.ByteArrayOutputStream

/**
 * `file://` 地址换回本机路径（docs/01「载入旧会话时用户发过的图和文件」）：核心照 URI 的规矩把路径里的空格、中文、表情转义成
 * `%XX`（UTF-8 的字节），这里按字节解回来。不是 `file://` 的、不是绝对路径的交回 null；坏的 `%` 原样留着。
 */
object FileUris {
    fun path(uri: String): String? {
        if (!uri.startsWith(PREFIX)) return null
        var rest = uri.substring(PREFIX.length)
        if (rest.startsWith(LOCALHOST)) rest = rest.substring(LOCALHOST.length - 1)
        if (!rest.startsWith("/")) return null
        return decode(rest)
    }

    /** 按 `%XX` 解码（UTF-8）。 */
    fun decode(s: String): String {
        if ('%' !in s) return s
        val out = ByteArrayOutputStream(s.length)
        var i = 0
        while (i < s.length) {
            val ch = s[i]
            val hi = if (ch == '%' && i + 2 < s.length) hex(s[i + 1]) else -1
            val lo = if (hi >= 0) hex(s[i + 2]) else -1
            if (hi >= 0 && lo >= 0) {
                out.write(hi * 16 + lo)
                i += 3
                continue
            }
            // 一个字符（可能是代理对）照原样写成 UTF-8。
            val end = if (Character.isHighSurrogate(ch) && i + 1 < s.length) i + 2 else i + 1
            out.write(s.substring(i, end).toByteArray(Charsets.UTF_8))
            i = end
        }
        return out.toString(Charsets.UTF_8.name())
    }

    private fun hex(c: Char): Int = when (c) {
        in '0'..'9' -> c - '0'
        in 'a'..'f' -> c - 'a' + 10
        in 'A'..'F' -> c - 'A' + 10
        else -> -1
    }

    private const val PREFIX = "file://"
    private const val LOCALHOST = "localhost/"
}
