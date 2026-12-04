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

    private fun strip(bytes: ByteArray, orientation: Int): ByteArray =
        ByteArrayOutputStream().also { ImageMeta.stripJpeg(ByteArrayInputStream(bytes), it, orientation) }.toByteArray()

    @Test
    fun aJpegLosesExifXmpAndCommentsButKeepsTheImage() {
        val photo = soi + jfif + gps + xmp + icc + comment + dqt + sof + sos + scan
        val out = strip(photo, 1)
        assertArrayEquals(soi + jfif + icc + dqt + sof + sos + scan, out)
        assertFalse(String(out).contains("北纬"))
        assertFalse(String(out).contains("拍摄地点"))
    }

    @Test
    fun aTurnedPhotoKeepsOnlyItsOrientation() {
        // 相机的 JPEG 常常没有 JFIF、一开头就是 EXIF：方向那一段放在最前面
        val photo = soi + gps + dqt + sof + sos + scan
        val out = strip(photo, 6)
        val exif = ImageMeta.minimalExif(6)
        assertArrayEquals(soi + exif + dqt + sof + sos + scan, out)
        assertEquals(0xE1, exif[1].toInt() and 0xFF)
        assertEquals(exif.size - 2, ((exif[2].toInt() and 0xFF) shl 8) or (exif[3].toInt() and 0xFF))
        assertEquals(6, exif[exif.size - 7].toInt())
        assertTrue(ImageMeta.swapsSides(6))
        assertFalse(ImageMeta.swapsSides(3))
        // 有 JFIF 的接在 JFIF 后面
        assertArrayEquals(soi + jfif + exif + dqt + sof + sos + scan, strip(soi + jfif + gps + dqt + sof + sos + scan, 6))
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
        strip(soi + jfif + seg(0xE1, ByteArray(40)).copyOf(20), 1)
    }

    @Test
    fun onlyPngAndJpegWithinTheCoreLimitsGoAsTheyAre() {
        // 截图、几 MB 的照片：原样交，边长超过 2000 的核心缩
        assertTrue(AttachRules.passThrough("image/jpeg", 3L * 1024 * 1024, 4000, 3000))
        assertTrue(AttachRules.passThrough("image/png", AttachRules.PASS_BYTES, 8000, 8000))
        // 大小查不到（0、写完再看）的也先试
        assertTrue(AttachRules.passThrough("image/jpeg", 0, 640, 480))
        // 36 MB 的 PNG 原样交（帮手七十四起发的时候边读边写，不在内存里拼整张；核心收原图到 40 MB）
        assertTrue(AttachRules.passThrough("image/png", 36L * 1024 * 1024, 4000, 3000))
        // 超过核心上限的、边长超过核心上限的、别的格式：应用自己缩到 2000
        assertFalse(AttachRules.passThrough("image/png", 41L * 1024 * 1024, 4000, 3000))
        assertFalse(AttachRules.passThrough("image/jpeg", AttachRules.PASS_BYTES + 1, 4000, 3000))
        assertFalse(AttachRules.passThrough("image/jpeg", 1024, 8001, 10))
        assertFalse(AttachRules.passThrough("image/gif", 1024, 100, 100))
        assertFalse(AttachRules.passThrough("image/webp", 1024, 100, 100))
        assertFalse(AttachRules.passThrough("image/heif", 1024, 100, 100))
        assertFalse(AttachRules.passThrough(null, 1024, 100, 100))
        assertEquals(2000, AttachRules.MAX_SIDE)
    }
}
