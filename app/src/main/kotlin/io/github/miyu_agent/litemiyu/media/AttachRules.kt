package io.github.miyu_agent.litemiyu.media

import io.github.miyu_agent.litemiyu.acp.PictureLimits
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.util.Locale

/** 附件的几条规矩（不碰 Android，单元测试直接测）。 */
object AttachRules {
    /**
     * 这张图原样交给核心（只去掉照片里的说明，[ImageMeta]），还是应用自己解码、缩小、重新编码（docs/02 第七节第 6 条）：核心认得的格式
     * （PNG、JPEG、GIF、WebP：核心只认这四种的文件头，约定「变基到主线 e487f6b」第二节）、文件不超过 [limits] 的大小、宽高都不超过它的边长、
     * 方向是正的（[orientation] 是 EXIF 的方向，0、1 是正的；核心不转，转过的应用转正再编）原样交；别的一律应用自己缩到上限以内
     * （HEIC、BMP 这些核心不认的也是）。[bytes] 不知道的是 -1（写完再看）。
     */
    fun passThrough(mime: String?, bytes: Long, width: Int, height: Int, orientation: Int, limits: PictureLimits): Boolean =
        mime in PASS_TYPES && bytes <= limits.maxBytes && width in 1..limits.maxSide && height in 1..limits.maxSide &&
            orientation in 0..1

    private val PASS_TYPES = setOf("image/jpeg", "image/png", "image/gif", "image/webp")

    /**
     * 核心量 JPEG 的宽高只看开头这么多字节（litemiyu2 `attach.rs` 的 `HEAD`，约定第二节）：帧头（SOF）在这以后的核心认不出、回
     * `attachment_not_image`，这样的原样交不了，应用重新编（编出来的帧头在最前面）。
     */
    const val CORE_HEAD_BYTES = 256L * 1024

    /** 重新编的 JPEG 先用的质量、降一档的质量。 */
    const val QUALITY = 85
    const val LOW_QUALITY = 70

    /** 缩到上限以内时最长边最小缩到这么多（上限更小的照上限）：还超大小的不再往下缩（缩成糊的没有用），算超出限制。 */
    const val MIN_SIDE = 1000

    /** 缩的一档：最长边缩到 [side] 以内，JPEG 用 [quality]（PNG 无损，不看它）。 */
    data class Rung(val side: Int, val quality: Int)

    /**
     * 重新编码时一档一档试，编出来的文件不超过上限的大小就停（[ImageCodec.prepare]）：先照上限的边长、质量 [QUALITY]；JPEG 再降到
     * [LOW_QUALITY]；再每次缩成四分之三，到 [MIN_SIDE]（上限更小的到上限）为止。最后一档还超的算超出限制。
     */
    fun rungs(png: Boolean, maxSide: Int): List<Rung> {
        val floor = minOf(MIN_SIDE, maxSide)
        val out = ArrayList<Rung>()
        out += Rung(maxSide, QUALITY)
        if (!png) out += Rung(maxSide, LOW_QUALITY)
        var side = maxSide * 3 / 4
        while (side >= floor) {
            out += Rung(side, if (png) QUALITY else LOW_QUALITY)
            side = side * 3 / 4
        }
        return out
    }

    /** 上限的大小给人看（MB，1024 进位）：整数的不带小数（`5`），别的一位小数（`1.5`）。 */
    fun megabytes(bytes: Long): String {
        val mb = bytes / (1024.0 * 1024.0)
        val r = Math.round(mb * 10) / 10.0
        return if (r == Math.floor(r)) r.toLong().toString() else String.format(Locale.ROOT, "%.1f", r)
    }

    /** 大于它的文件拷之前先问一句。 */
    const val LARGE_FILE = 50L * 1024 * 1024

    /** 文字类的文件不大于它的内嵌进这句话，大的只给路径。 */
    const val EMBED_MAX = 32 * 1024

    /** 一句话最多带几张图、几个文件。 */
    const val MAX_PICTURES = 9
    const val MAX_FILES = 9

    /** 附件拷进工作目录下的这个文件夹（重放时认拼进字里的文件也照它，[io.github.miyu_agent.litemiyu.engine.ATTACH_FOLDER]）。 */
    const val FOLDER = io.github.miyu_agent.litemiyu.engine.ATTACH_FOLDER

    /**
     * 解码时的降采样倍数（2 的幂）：解出来的长边不小于 [target]，又尽量小（省内存）。图本来就不大的是 1。
     */
    fun sampleSize(width: Int, height: Int, target: Int): Int {
        if (width <= 0 || height <= 0 || target <= 0) return 1
        val longSide = maxOf(width, height)
        var s = 1
        while (longSide / (s * 2) >= target) s *= 2
        return s
    }

    /** 显示时解码的长边取几档（2 的幂，128～2048）：同一张图在差不多大的地方显示时共用缓存里的一份。 */
    fun bucket(px: Int): Int {
        var b = 128
        while (b < px && b < 2048) b *= 2
        return b
    }

    /** 缩到长边不超过 [maxSide]（等比，至少 1 像素）；本来就不超过的原样。 */
    fun fitWithin(width: Int, height: Int, maxSide: Int): Pair<Int, Int> {
        val longSide = maxOf(width, height)
        if (longSide <= maxSide) return width to height
        val scale = maxSide.toDouble() / longSide
        return maxOf(1, Math.round(width * scale).toInt()) to maxOf(1, Math.round(height * scale).toInt())
    }

    /**
     * 文件名里不能用的去掉：路径的分隔符、控制字符；首尾的空格和点去掉。剩下空的叫 [fallback]。
     * 名字太长的（Android 的文件系统一个名字最多 255 字节）从中间截，扩展名留着。
     */
    fun safeName(name: String, fallback: String = "file"): String {
        val cleaned = buildString {
            for (ch in name) if (ch != '/' && ch != '\\' && ch != '\u0000' && !ch.isISOControl()) append(ch)
        }.trim().trim('.').trim()
        if (cleaned.isEmpty()) return fallback
        if (cleaned.toByteArray(Charsets.UTF_8).size <= 200) return cleaned
        val dot = cleaned.lastIndexOf('.')
        val ext = if (dot > 0 && cleaned.length - dot <= 12) cleaned.substring(dot) else ""
        var stem = cleaned.substring(0, cleaned.length - ext.length)
        while ((stem + ext).toByteArray(Charsets.UTF_8).size > 200) stem = stem.dropLast(1)
        return stem + ext
    }

    /** 重名的加序号：`报告.pdf` → `报告 (2).pdf` → `报告 (3).pdf`……[taken] 说某个名字是不是已经有了。 */
    fun uniqueName(name: String, taken: (String) -> Boolean): String {
        if (!taken(name)) return name
        val dot = name.lastIndexOf('.')
        val (stem, ext) = if (dot > 0) name.substring(0, dot) to name.substring(dot) else name to ""
        var n = 2
        while (true) {
            val candidate = "$stem ($n)$ext"
            if (!taken(candidate)) return candidate
            n++
        }
    }

    /**
     * 文字类的小文件：不大于 [limit] 字节、是合法的 UTF-8、没有 NUL 和别的控制字符（制表、换行、回车除外）的，交回内容；
     * 别的（二进制、太大、别的编码）交回 null。开头的 BOM 去掉。
     */
    fun textOrNull(bytes: ByteArray, limit: Int = EMBED_MAX): String? {
        if (bytes.size > limit) return null
        val decoder = Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
        val text = try {
            decoder.decode(ByteBuffer.wrap(bytes)).toString()
        } catch (_: CharacterCodingException) {
            return null
        }
        if (text.any { it.isISOControl() && it != '\n' && it != '\r' && it != '\t' && it != '\u000C' }) return null
        return text.removePrefix("﻿")
    }

    /** 文件的大小给人看：`512 B`、`34 KB`、`1.2 MB`、`3.4 GB`（1024 进位）。 */
    fun sizeLabel(bytes: Long): String {
        if (bytes < 1024) return "$bytes B"
        val units = listOf("KB", "MB", "GB", "TB")
        var v = bytes / 1024.0
        var k = 0
        while (v >= 1024 && k < units.size - 1) {
            v /= 1024
            k++
        }
        val shown = if (v >= 10 || k == 0) Math.round(v).toString() else String.format(Locale.ROOT, "%.1f", v).removeSuffix(".0")
        return "$shown ${units[k]}"
    }
}
