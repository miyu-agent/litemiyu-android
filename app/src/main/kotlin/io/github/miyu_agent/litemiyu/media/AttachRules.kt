package io.github.miyu_agent.litemiyu.media

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.util.Locale

/** 附件的几条规矩（不碰 Android，单元测试直接测）。 */
object AttachRules {
    /**
     * 应用自己缩的图（GIF、WebP、HEIC 这些，和超过核心上限的 PNG、JPEG）长边缩到这么多像素以内：同核心自己缩到的（litemiyu2
     * `picture::SEND_SIDE`，IM-1），核心收到以后不再缩第二遍。
     */
    const val MAX_SIDE = 2000

    /** 核心收 PNG、JPEG 原图的上限（litemiyu2 `picture::MAX_INPUT_BYTES`）。 */
    const val CORE_INPUT_BYTES = 40L * 1024 * 1024

    /**
     * 原样交的 PNG、JPEG 最大多少字节：同核心不缩、原样存的那条线（litemiyu2 `picture::MAX_BYTES`）。不放宽到核心的 [CORE_INPUT_BYTES]：
     * 图是整张编成 base64 放进一行 JSON 交给核心的，36 MB 的 PNG 在 192 MB 的堆上编 base64 时内存不够、应用崩了（帮手七十三在模拟器上
     * 实测）。超过它的应用自己缩到 [MAX_SIDE]，核心收到时已经不超过，不再缩第二遍；不超过它、边长超过 2000 的由核心缩。结果都只缩一遍。
     */
    const val PASS_BYTES = 5L * 1024 * 1024

    /** 核心收图每一边的上限（litemiyu2 `picture::MAX_SIDE`），超过的核心不收（`attachment_too_big`）。 */
    const val CORE_MAX_SIDE = 8000

    /**
     * 这张图原样交给核心（只去掉照片里的说明，[ImageMeta]），还是应用自己解码、缩小、重新编码：PNG、JPEG 不超过 [PASS_BYTES] 的
     * 原样交（核心 IM-1 起自己缩到 2000 像素以内），别的格式、更大的应用自己缩（不让人碰到核心拦下）。[bytes] 不知道的是 0（写完再看）。
     */
    fun passThrough(mime: String?, bytes: Long, width: Int, height: Int): Boolean =
        mime in PASS_TYPES && bytes in 0..PASS_BYTES && width in 1..CORE_MAX_SIDE && height in 1..CORE_MAX_SIDE

    private val PASS_TYPES = setOf("image/jpeg", "image/png")

    /** 编码以后超过这个数就降质量、再缩（给核心的上限留余量）。 */
    const val TARGET_BYTES = 4L * 1024 * 1024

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
