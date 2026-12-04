package io.github.miyu_agent.litemiyu.media

import java.io.DataInputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/**
 * 原样交给核心的 PNG、JPEG（核心 IM-1 起自己缩到 2000 像素以内，docs/01 末尾「变基以后的变化」第 4 条）：像素一个不动，只去掉照片里
 * 带的说明（拍摄地点、相机、时刻之类），不交给模型。原来应用自己解码、缩到 2048、重新编码，顺带去掉了这些；现在不再自己缩，改成在
 * 文件这一层去掉（不加依赖、不解码，不占一张图的内存）。不碰 Android，单元测试直接测。
 *
 * - JPEG：留 JFIF（APP0）、颜色（APP2 ICC、APP14 Adobe）和图像本身的段；EXIF、XMP（APP1）、别的 APPn、注释（COM）去掉。照片转过方向的
 *   （EXIF 的方向不是 1）补一段只有方向这一项的最小 EXIF：核心缩图时照它转正（`picture/jpeg.rs`），不缩的交给模型时也带着。
 * - PNG：去掉文字说明和 EXIF 那几种块（tEXt、zTXt、iTXt、eXIf、tIME），别的块连 CRC 原样拷。
 *
 * 读不懂的（不是这两种、文件坏了）抛 [IOException]，调用的照原来的路子解码、缩小、重新编码。
 */
object ImageMeta {
    /** 把 [input] 的 JPEG 去掉说明写进 [output]；[orientation] 是 EXIF 里的方向（1～8，读不到的是 1）。 */
    fun stripJpeg(input: InputStream, output: OutputStream, orientation: Int) {
        val inp = DataInputStream(input.buffered())
        if (inp.readUnsignedByte() != 0xFF || inp.readUnsignedByte() != 0xD8) throw IOException("not a JPEG")
        output.write(byteArrayOf(0xFF.toByte(), 0xD8.toByte()))
        var turned = orientation !in 2..8
        while (true) {
            var marker = inp.readUnsignedByte()
            if (marker != 0xFF) throw IOException("bad JPEG marker")
            // 段和段之间可以垫几个 0xFF
            while (marker == 0xFF) marker = inp.readUnsignedByte()
            if (marker == 0xD9) {
                output.write(byteArrayOf(0xFF.toByte(), 0xD9.toByte()))
                return
            }
            // 没有长度的那几种（RSTn、TEM）原样
            if (marker in 0xD0..0xD7 || marker == 0x01) {
                output.write(byteArrayOf(0xFF.toByte(), marker.toByte()))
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
            // 方向那一段放在 JFIF 后面、别的段前面（EXIF 本来就在这里）
            if (!turned && marker != 0xE0) {
                output.write(minimalExif(orientation))
                turned = true
            }
            if (keep) {
                output.write(byteArrayOf(0xFF.toByte(), marker.toByte(), (len ushr 8).toByte(), len.toByte()))
                output.write(body)
            }
            if (marker == 0xDA) {
                // 图像的数据：到文件末尾原样拷（里面的 FFD9 也在里面）
                inp.copyTo(output)
                return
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

    /** 方向（[orientation]，2～8）转过 90 度的（5～8）宽高要对调。 */
    fun swapsSides(orientation: Int): Boolean = orientation in 5..8

    /** 只有方向这一项的 EXIF 段（APP1）：大端的 TIFF 头、一个 IFD、一项 0x0112。 */
    internal fun minimalExif(orientation: Int): ByteArray {
        val tiff = byteArrayOf(
            0x4D, 0x4D, 0x00, 0x2A, 0x00, 0x00, 0x00, 0x08, // MM、42、IFD 在第 8 字节
            0x00, 0x01, // 一项
            0x01, 0x12, 0x00, 0x03, 0x00, 0x00, 0x00, 0x01, // 方向，SHORT，1 个
            0x00, orientation.toByte(), 0x00, 0x00, // 值（左对齐在 4 字节里）
            0x00, 0x00, 0x00, 0x00, // 没有下一个 IFD
        )
        val head = "Exif\u0000\u0000".toByteArray(Charsets.ISO_8859_1)
        val len = 2 + head.size + tiff.size
        return byteArrayOf(0xFF.toByte(), 0xE1.toByte(), (len ushr 8).toByte(), len.toByte()) + head + tiff
    }

    private val PNG_SIG = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
    private val DROPPED_PNG = setOf("tEXt", "zTXt", "iTXt", "eXIf", "tIME")
}
