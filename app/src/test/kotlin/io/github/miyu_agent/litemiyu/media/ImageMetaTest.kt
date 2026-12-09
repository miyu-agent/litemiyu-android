package io.github.miyu_agent.litemiyu.media

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.zip.CRC32

/** 原样交给核心的 PNG、JPEG 只去掉说明（[ImageMeta]），图像的字节一个不动；什么时候原样交（[AttachRules.passThrough]）。 */
class ImageMetaTest {
    private fun seg(marker: Int, body: ByteArray): ByteArray =
        byteArrayOf(0xFF.toByte(), marker.toByte(), ((body.size + 2) ushr 8).toByte(), (body.size + 2).toByte()) + body

    private val soi = byteArrayOf(0xFF.toByte(), 0xD8.toByte())
    private val jfif = seg(0xE0, "JFIF\u0000\u0001\u0002".toByteArray(Charsets.ISO_8859_1))
    private val gps = seg(0xE1, "Exif\u0000\u0000MM 北纬35度📍 相机".toByteArray())
    private val xmp = seg(0xE1, "http://ns.adobe.com/xap/1.0/\u0000<x:xmpmeta>拍摄地点</x:xmpmeta>".toByteArray())
    private val icc = seg(0xE2, "ICC_PROFILE\u0000颜色".toByteArray())
    private val comment = seg(0xFE, "注释🙂".toByteArray())
    private val dqt = seg(0xDB, ByteArray(65) { it.toByte() })
    private val sof = seg(0xC0, byteArrayOf(8, 0, 2, 0, 3, 1, 1, 0x11, 0))
    private val sos = seg(0xDA, byteArrayOf(1, 1, 0, 0, 0x3F, 0))
    // 图像的数据里有 FF 00、FF D9 也照拷
    private val scan = byteArrayOf(0x12, 0xFF.toByte(), 0x00, 0x34, 0xFF.toByte(), 0xD9.toByte())

    private fun strip(bytes: ByteArray): ByteArray = ByteArrayOutputStream().also { ImageMeta.stripJpeg(ByteArrayInputStream(bytes), it) }.toByteArray()

    private fun sofEnd(bytes: ByteArray): Long = ImageMeta.stripJpeg(ByteArrayInputStream(bytes), ByteArrayOutputStream())

    @Test
    fun aJpegLosesExifXmpAndCommentsButKeepsTheImage() {
        val photo = soi + jfif + gps + xmp + icc + comment + dqt + sof + sos + scan
        val out = strip(photo)
        assertArrayEquals(soi + jfif + icc + dqt + sof + sos + scan, out)
        assertFalse(String(out).contains("北纬"))
        assertFalse(String(out).contains("拍摄地点"))
    }

    @Test
    fun theFrameHeaderEndIsCountedInTheStrippedFile() {
        // 去掉的 EXIF 不算：核心读的是去掉以后的文件
        val photo = soi + jfif + gps + xmp + icc + dqt + sof + sos + scan
        assertEquals((soi + jfif + icc + dqt + sof).size.toLong(), sofEnd(photo))
        // 前面一大段颜色（APP2）留着：帧头落在核心读的那一截以外
        val big = seg(0xE2, ByteArray(60_000)).let { it + it + it + it + it }
        assertTrue(sofEnd(soi + jfif + big + dqt + sof + sos + scan) > AttachRules.CORE_HEAD_BYTES)
        // DHT（C4）不是帧头；没有帧头的是 -1
        assertEquals(-1L, sofEnd(soi + jfif + seg(0xC4, ByteArray(20)) + sos + scan))
    }

    private fun chunk(type: String, data: ByteArray): ByteArray {
        val t = type.toByteArray(Charsets.ISO_8859_1)
        val crc = CRC32().apply { update(t); update(data) }.value
        val len = data.size
        return byteArrayOf((len ushr 24).toByte(), (len ushr 16).toByte(), (len ushr 8).toByte(), len.toByte()) + t + data +
            byteArrayOf((crc ushr 24).toByte(), (crc ushr 16).toByte(), (crc ushr 8).toByte(), crc.toByte())
    }

    @Test
    fun aPngLosesTextAndExifChunks() {
        val sig = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        val ihdr = chunk("IHDR", ByteArray(13) { 1 })
        val text = chunk("tEXt", "Comment\u0000截图里的说明🙂".toByteArray())
        val itxt = chunk("iTXt", "XML:com.adobe.xmp\u0000\u0000\u0000\u0000\u0000地点".toByteArray())
        val exif = chunk("eXIf", "MM\u0000*北纬".toByteArray())
        val time = chunk("tIME", ByteArray(7))
        val srgb = chunk("sRGB", byteArrayOf(0))
        val idat = chunk("IDAT", ByteArray(200_000) { (it * 7).toByte() })
        val iend = chunk("IEND", ByteArray(0))
        val out = ByteArrayOutputStream().also {
            ImageMeta.stripPng(ByteArrayInputStream(sig + ihdr + text + srgb + itxt + exif + time + idat + iend), it)
        }.toByteArray()
        assertArrayEquals(sig + ihdr + srgb + idat + iend, out)
    }

    @Test(expected = IOException::class)
    fun aGifIsNotAPng() {
        ImageMeta.stripPng(ByteArrayInputStream("GIF89a........".toByteArray()), ByteArrayOutputStream())
    }

    @Test(expected = IOException::class)
    fun aCutJpegIsRefused() {
        strip(soi + jfif + seg(0xE1, ByteArray(40)).copyOf(20))
    }

    private fun webp(vararg chunks: ByteArray): ByteArray {
        val body = "WEBP".toByteArray(Charsets.ISO_8859_1) + chunks.fold(ByteArray(0)) { a, b -> a + b }
        val n = body.size
        return "RIFF".toByteArray(Charsets.ISO_8859_1) + byteArrayOf(n.toByte(), (n ushr 8).toByte(), (n ushr 16).toByte(), (n ushr 24).toByte()) + body
    }

    private fun riff(type: String, data: ByteArray): ByteArray {
        val n = data.size
        val pad = if (n % 2 == 1) byteArrayOf(0) else ByteArray(0)
        return type.toByteArray(Charsets.ISO_8859_1) + byteArrayOf(n.toByte(), (n ushr 8).toByte(), (n ushr 16).toByte(), (n ushr 24).toByte()) + data + pad
    }

    @Test
    fun aWebpLosesExifAndXmpAndItsFlags() {
        // 扩展头：标记 0x2C（ICC 0x20、EXIF 0x08、XMP 0x04）、三个保留字节、宽高
        val vp8x = riff("VP8X", byteArrayOf(0x2C, 0, 0, 0, 99, 0, 0, 49, 0, 0))
        val iccp = riff("ICCP", "颜色".toByteArray())
        val image = riff("VP8L", ByteArray(101) { (it * 3).toByte() })
        val exif = riff("EXIF", "MM\u0000*北纬35度📍".toByteArray())
        val xmp = riff("XMP ", "<x:xmpmeta>拍摄地点</x:xmpmeta>".toByteArray())
        val photo = webp(vp8x, iccp, image, exif, xmp)
        val out = ByteArrayOutputStream().also { o -> ImageMeta.stripWebp({ ByteArrayInputStream(photo) }, o) }.toByteArray()
        val vp8xClean = vp8x.copyOf().also { it[8] = 0x20 }
        assertArrayEquals(webp(vp8xClean, iccp, image), out)
        assertFalse(String(out).contains("北纬"))
    }

    @Test
    fun animationIsReadFromTheHeadersOnly() {
        fun gif(frames: Int): ByteArray {
            // 头、逻辑屏幕（带 2 色的全局颜色表）、一个注释扩展、frames 帧（每帧一个图像块、一段数据）、结尾
            val head = "GIF89a".toByteArray(Charsets.ISO_8859_1) + byteArrayOf(10, 0, 10, 0, 0x80.toByte(), 0, 0) + ByteArray(6)
            val note = byteArrayOf(0x21, 0xFE.toByte(), 3) + "动".toByteArray() + byteArrayOf(0)
            val frame = byteArrayOf(0x2C, 0, 0, 0, 0, 10, 0, 10, 0, 0, 2, 2, 0x4C, 0x01, 0)
            var out = head + note
            repeat(frames) { out += frame }
            return out + byteArrayOf(0x3B)
        }
        assertFalse(ImageMeta.animated(ByteArrayInputStream(gif(1)), "image/gif"))
        assertTrue(ImageMeta.animated(ByteArrayInputStream(gif(3)), "image/gif"))
        val still = webp(riff("VP8X", byteArrayOf(0x10, 0, 0, 0, 9, 0, 0, 9, 0, 0)), riff("VP8L", ByteArray(5)))
        val moving = webp(riff("VP8X", byteArrayOf(0x12, 0, 0, 0, 9, 0, 0, 9, 0, 0)), riff("ANIM", ByteArray(6)))
        assertFalse(ImageMeta.animated(ByteArrayInputStream(still), "image/webp"))
        assertTrue(ImageMeta.animated(ByteArrayInputStream(moving), "image/webp"))
        assertFalse(ImageMeta.animated(ByteArrayInputStream(webp(riff("VP8 ", ByteArray(10)))), "image/webp"))
        // 别的格式、截断的：不算会动
        assertFalse(ImageMeta.animated(ByteArrayInputStream(soi + jfif), "image/jpeg"))
        assertFalse(ImageMeta.animated(ByteArrayInputStream(gif(2).copyOf(20)), "image/gif"))
    }
}
