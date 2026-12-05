package io.github.miyu_agent.litemiyu.media

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream

class ImageCheckTest {
    private fun chunk(out: ByteArrayOutputStream, type: String, data: ByteArray) {
        val n = data.size
        out.write(byteArrayOf((n ushr 24).toByte(), (n ushr 16).toByte(), (n ushr 8).toByte(), n.toByte()))
        out.write(type.toByteArray(Charsets.US_ASCII))
        out.write(data)
        out.write(byteArrayOf(1, 2, 3, 4)) // 校验：这里不查
    }

    /** 一张结构完整的 PNG：IHDR、一段带中文和表情的说明（tEXt）、两块 IDAT、IEND。 */
    private fun png(trailing: ByteArray = ByteArray(0)): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(byteArrayOf(0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte(), 0x0D, 0x0A, 0x1A, 0x0A))
        chunk(out, "IHDR", ByteArray(13) { it.toByte() })
        chunk(out, "tEXt", "Comment\u0000截图📸 /storage/emulated/0/Pictures/屏幕截图_20261205.png".toByteArray())
        chunk(out, "IDAT", ByteArray(70_000) { (it * 31).toByte() })
        chunk(out, "IDAT", ByteArray(3_000) { (it * 7).toByte() })
        chunk(out, "IEND", ByteArray(0))
        out.write(trailing)
        return out.toByteArray()
    }

    private fun stream(b: ByteArray) = ByteArrayInputStream(b)

    @Test
    fun aWholePngIsComplete() {
        assertTrue(ImageCheck.pngComplete(stream(png())))
    }

    @Test
    fun bytesAfterIendDoNotMatter() {
        assertTrue(ImageCheck.pngComplete(stream(png("尾巴🐾".toByteArray()))))
    }

    @Test
    fun aPngCutAnywhereBeforeIendIsNotComplete() {
        val whole = png()
        // 签名中间、第一块的头中间、IDAT 中间、IEND 的头只剩一半、IEND 前面刚好断开
        for (cut in listOf(0, 5, 12, 40, 20_000, whole.size - 6, whole.size - 12)) {
            assertFalse("截到 $cut 字节", ImageCheck.pngComplete(stream(whole.copyOf(cut))))
        }
    }

    @Test
    fun aStreamThatWillNotSkipIsReadThrough() {
        // 有的流 skip 只交回 0：一个字节一个字节读过去，结论一样
        class NoSkip(b: ByteArray) : InputStream() {
            private val inner = ByteArrayInputStream(b)
            override fun read(): Int = inner.read()
            override fun skip(n: Long): Long = 0
        }
        assertTrue(ImageCheck.pngComplete(NoSkip(png())))
        assertFalse(ImageCheck.pngComplete(NoSkip(png().copyOf(50_000))))
    }

    @Test
    fun notAPngIsLeftToTheOtherChecks() {
        val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 0, 16, 'J'.code.toByte(), 'F'.code.toByte(), 'I'.code.toByte(), 'F'.code.toByte())
        assertTrue(ImageCheck.pngComplete(stream(jpeg)))
    }
}
