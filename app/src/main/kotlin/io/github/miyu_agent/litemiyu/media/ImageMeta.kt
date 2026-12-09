package io.github.miyu_agent.litemiyu.media

import java.io.DataInputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/**
 * 原样交给核心的图（[AttachRules.passThrough]；核心不缩、不改，原样发给模型）：像素一个不动，只去掉照片里带的说明（拍摄地点、相机、
 * 时刻之类），不交给模型。在文件这一层去掉（不加依赖、不解码，不占一张图的内存）。不碰 Android，单元测试直接测。
 *
 * - JPEG：留 JFIF（APP0）、颜色（APP2 ICC、APP14 Adobe）和图像本身的段；EXIF、XMP（APP1）、别的 APPn、注释（COM）去掉。方向转过的
 *   照片不原样交（核心不转，应用转正以后重新编），这里不再补方向。
 * - PNG：去掉文字说明和 EXIF 那几种块（tEXt、zTXt、iTXt、eXIf、tIME），别的块连 CRC 原样拷。
 * - WebP：去掉 EXIF、XMP 两种块，扩展头（VP8X）里这两样的标记跟着清掉，RIFF 的长度跟着改。
 * - GIF：原样（GIF 没有放拍摄地点的地方）。
 *
 * 读不懂的（不是这几种、文件坏了）抛 [IOException]，调用的照重新编码的路子走。
 */
object ImageMeta {
    /**
     * 把 [input] 的 JPEG 去掉说明写进 [output]。交回写出来的文件里帧头（SOF）那一段结束在第几个字节（核心量宽高要在
     * [AttachRules.CORE_HEAD_BYTES] 以内读到它）；没有帧头的是 -1。
     */
    fun stripJpeg(input: InputStream, output: OutputStream): Long {
        val inp = DataInputStream(input.buffered())
        if (inp.readUnsignedByte() != 0xFF || inp.readUnsignedByte() != 0xD8) throw IOException("not a JPEG")
        output.write(byteArrayOf(0xFF.toByte(), 0xD8.toByte()))
        var written = 2L
        var sofEnd = -1L
        while (true) {
            var marker = inp.readUnsignedByte()
            if (marker != 0xFF) throw IOException("bad JPEG marker")
            // 段和段之间可以垫几个 0xFF
            while (marker == 0xFF) marker = inp.readUnsignedByte()
            if (marker == 0xD9) {
                output.write(byteArrayOf(0xFF.toByte(), 0xD9.toByte()))
                return sofEnd
            }
            // 没有长度的那几种（RSTn、TEM）原样
            if (marker in 0xD0..0xD7 || marker == 0x01) {
                output.write(byteArrayOf(0xFF.toByte(), marker.toByte()))
                written += 2
                continue
            }
            val len = inp.readUnsignedShort()
            if (len < 2) throw IOException("bad JPEG segment length")
            val body = ByteArray(len - 2)
            inp.readFully(body)
            val keep = when (marker) {
                0xE0, 0xE2, 0xEE -> true
                in 0xE1..0xEF, 0xFE -> false
                else -> true
            }
            if (keep) {
                output.write(byteArrayOf(0xFF.toByte(), marker.toByte(), (len ushr 8).toByte(), len.toByte()))
                output.write(body)
                written += 2 + len
                if (sofEnd < 0 && isSof(marker)) sofEnd = written
            }
            if (marker == 0xDA) {
                // 图像的数据：到文件末尾原样拷（里面的 FFD9 也在里面）
                inp.copyTo(output)
                return sofEnd
            }
        }
    }

    /** 把 [input] 的 PNG 去掉文字说明和 EXIF 写进 [output]。 */
    fun stripPng(input: InputStream, output: OutputStream) {
        val inp = DataInputStream(input.buffered())
        val sig = ByteArray(8)
        inp.readFully(sig)
        if (!sig.contentEquals(PNG_SIG)) throw IOException("not a PNG")
        output.write(sig)
        while (true) {
            val len = try {
                inp.readInt()
            } catch (_: EOFException) {
                throw IOException("PNG ends before IEND")
            }
            if (len < 0) throw IOException("bad PNG chunk length")
            val type = ByteArray(4)
            inp.readFully(type)
            val name = String(type, Charsets.ISO_8859_1)
            val keep = name !in DROPPED_PNG
            if (keep) {
                output.write(byteArrayOf((len ushr 24).toByte(), (len ushr 16).toByte(), (len ushr 8).toByte(), len.toByte()))
                output.write(type)
            }
            // 块的内容加 4 字节 CRC：一段段拷，不整块读进内存（IDAT 可能很大）
            var left = len.toLong() + 4
            val buf = ByteArray(64 * 1024)
            while (left > 0) {
                val n = inp.read(buf, 0, minOf(buf.size.toLong(), left).toInt())
                if (n < 0) throw IOException("PNG chunk cut short")
                if (keep) output.write(buf, 0, n)
                left -= n
            }
            if (name == "IEND") return
        }
    }

    /** 帧头：SOF0～SOF15，去掉 DHT（C4）、JPG（C8）、DAC（CC）（同核心 `picture.rs` 的 `jpeg`）。 */
    private fun isSof(marker: Int): Boolean = marker in 0xC0..0xCF && marker != 0xC4 && marker != 0xC8 && marker != 0xCC

    /**
     * 把 [open] 打开的 WebP 去掉 EXIF、XMP 写进 [output]（读两遍：头一遍算去掉以后有多长，RIFF 的头里要写）。
     */
    fun stripWebp(open: () -> InputStream, output: OutputStream) {
        val dropped = open().use { input -> webpChunks(DataInputStream(input.buffered()), null) }
        open().use { input ->
            val inp = DataInputStream(input.buffered())
            val head = ByteArray(12)
            inp.readFully(head)
            val size = le32(head, 4) - dropped
            output.write(head, 0, 4)
            output.write(byteArrayOf(size.toByte(), (size ushr 8).toByte(), (size ushr 16).toByte(), (size ushr 24).toByte()))
            output.write(head, 8, 4)
            webpChunks(inp, output)
        }
    }

    /**
     * 一块块走过 RIFF 头以后的 WebP（[inp] 已经读过 12 字节的头；头一遍 [output] 是 null，这时先读头）：EXIF、XMP 跳过，别的原样写进
     * [output]（扩展头清掉那两样的标记）。交回跳过了多少字节。
     */
    private fun webpChunks(inp: DataInputStream, output: OutputStream?): Long {
        if (output == null) {
            val head = ByteArray(12)
            inp.readFully(head)
            if (String(head, 0, 4, Charsets.ISO_8859_1) != "RIFF" || String(head, 8, 4, Charsets.ISO_8859_1) != "WEBP") throw IOException("not a WebP")
        }
        var dropped = 0L
        val buf = ByteArray(64 * 1024)
        val chunk = ByteArray(8)
        while (true) {
            val n = inp.read(chunk, 0, 1)
            if (n < 0) return dropped
            inp.readFully(chunk, 1, 7)
            val name = String(chunk, 0, 4, Charsets.ISO_8859_1)
            val len = le32(chunk, 4)
            if (len < 0) throw IOException("bad WebP chunk length")
            val padded = len + (len and 1)
            val keep = name != "EXIF" && name != "XMP "
            if (!keep) dropped += 8 + padded
            output?.takeIf { keep }?.write(chunk)
            var left = padded
            var first = true
            while (left > 0) {
                val r = inp.read(buf, 0, minOf(buf.size.toLong(), left).toInt())
                if (r < 0) throw IOException("WebP chunk cut short")
                // 扩展头的第一个字节是标记：清掉 EXIF（0x08）、XMP（0x04）
                if (first && name == "VP8X") buf[0] = (buf[0].toInt() and 0x08.inv() and 0x04.inv()).toByte()
                first = false
                if (keep) output?.write(buf, 0, r)
                left -= r
            }
        }
    }

    /**
     * 是不是会动的图：GIF 有不止一帧、WebP 的扩展头标着动画。别的格式、读不懂的交回假。只读、跳过，不解码。
     */
    fun animated(input: InputStream, mime: String?): Boolean = try {
        val inp = DataInputStream(input.buffered())
        when (mime) {
            "image/gif" -> gifFrames(inp) > 1
            "image/webp" -> {
                val head = ByteArray(21)
                inp.readFully(head)
                String(head, 12, 4, Charsets.ISO_8859_1) == "VP8X" && head[20].toInt() and 0x02 != 0
            }
            else -> false
        }
    } catch (_: IOException) {
        false
    }

    /** GIF 有几帧（数到 2 就停）：头、逻辑屏幕、全局颜色表以后一块块走，图像块（0x2C）算一帧，扩展块（0x21）跳过。 */
    private fun gifFrames(inp: DataInputStream): Int {
        val head = ByteArray(13)
        inp.readFully(head)
        if (String(head, 0, 3, Charsets.ISO_8859_1) != "GIF") throw IOException("not a GIF")
        val packed = head[10].toInt() and 0xFF
        if (packed and 0x80 != 0) skip(inp, 3L shl ((packed and 0x07) + 1))
        var frames = 0
        while (true) {
            when (inp.readUnsignedByte()) {
                0x2C -> {
                    frames++
                    if (frames > 1) return frames
                    val desc = ByteArray(9)
                    inp.readFully(desc)
                    val p = desc[8].toInt() and 0xFF
                    if (p and 0x80 != 0) skip(inp, 3L shl ((p and 0x07) + 1))
                    inp.readUnsignedByte() // LZW 的最小码长
                    subBlocks(inp)
                }
                0x21 -> {
                    inp.readUnsignedByte() // 扩展的种类
                    subBlocks(inp)
                }
                0x3B -> return frames
                else -> throw IOException("bad GIF block")
            }
        }
    }

    private fun subBlocks(inp: DataInputStream) {
        while (true) {
            val n = inp.readUnsignedByte()
            if (n == 0) return
            skip(inp, n.toLong())
        }
    }

    private fun skip(inp: DataInputStream, count: Long) {
        var left = count
        while (left > 0) {
            val n = inp.skip(left)
            if (n > 0) {
                left -= n
            } else {
                inp.readUnsignedByte()
                left--
            }
        }
    }

    private fun le32(b: ByteArray, at: Int): Long =
        (b[at].toLong() and 0xFF) or ((b[at + 1].toLong() and 0xFF) shl 8) or ((b[at + 2].toLong() and 0xFF) shl 16) or ((b[at + 3].toLong() and 0xFF) shl 24)

    private val PNG_SIG = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
    private val DROPPED_PNG = setOf("tEXt", "zTXt", "iTXt", "eXIf", "tIME")
}
