package io.github.miyu_agent.litemiyu.acp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.InputStream

class LineReaderTest {
    private fun reader(text: String, max: Int = 1024) =
        LineReader(ByteArrayInputStream(text.toByteArray(Charsets.UTF_8)), max)

    @Test
    fun splitsLinesStripsCrAndKeepsTheLastLineWithoutNewline() {
        val r = reader("一\r\n二🙂\n\n最后一行没有换行✅")
        assertEquals("一", r.readLine())
        assertEquals("二🙂", r.readLine())
        assertEquals("", r.readLine())
        assertEquals("最后一行没有换行✅", r.readLine())
        assertNull(r.readLine())
        assertNull(r.readLine())
    }

    /** 每次只给几个字节的流：多字节的字（中文三字节、表情四字节）被切在任何一处都要拼回来。 */
    @Test
    fun multibyteCharactersSurviveAnySplit() {
        val line = "中文和表情结尾🙂"
        val bytes = (line + "\n" + line + "\n").toByteArray(Charsets.UTF_8)
        for (step in 1..7) {
            val r = LineReader(Trickle(bytes, step))
            assertEquals("step $step", line, r.readLine())
            assertEquals("step $step", line, r.readLine())
            assertNull(r.readLine())
        }
    }

    /** 读缓冲是 64 KiB：让表情正好跨在两次读的边界上。 */
    @Test
    fun emojiAcrossTheReadBufferBoundary() {
        for (pad in 65_532..65_536) {
            val line = "a".repeat(pad) + "🙂尾"
            val r = LineReader(ByteArrayInputStream((line + "\n").toByteArray(Charsets.UTF_8)))
            assertEquals(line, r.readLine())
        }
    }

    @Test
    fun aTooLongLineIsDroppedAndTheNextLineStillReads() {
        val r = reader("x".repeat(2000) + "\n下一行🙂\n" + "y".repeat(5000), max = 1024)
        try {
            r.readLine()
            fail("expected LineTooLongException")
        } catch (e: LineTooLongException) {
            assertEquals(2000L, e.length)
        }
        assertEquals("下一行🙂", r.readLine())
        try {
            r.readLine()
            fail("expected LineTooLongException at the end")
        } catch (e: LineTooLongException) {
            assertEquals(5000L, e.length)
        }
        assertNull(r.readLine())
    }

    @Test
    fun aLineOfExactlyTheLimitIsKept() {
        val r = reader("z".repeat(1024) + "\n", max = 1024)
        assertEquals(1024, r.readLine()!!.length)
    }

    @Test
    fun badUtf8BecomesReplacementCharacters() {
        val bytes = byteArrayOf(0x61, 0xE4.toByte(), 0xB8.toByte(), 0x0A, 0x62, 0x0A)
        val r = LineReader(ByteArrayInputStream(bytes))
        val first = r.readLine()!!
        assertEquals('a', first[0])
        assertEquals(true, first.length > 1 && first.drop(1).all { it == '�' })
        assertEquals("b", r.readLine())
    }

    /** 每次 read 最多给 [step] 个字节。 */
    private class Trickle(private val bytes: ByteArray, private val step: Int) : InputStream() {
        private var at = 0
        override fun read(): Int = if (at < bytes.size) bytes[at++].toInt() and 0xFF else -1
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (at >= bytes.size) return -1
            val n = minOf(step, len, bytes.size - at)
            System.arraycopy(bytes, at, b, off, n)
            at += n
            return n
        }
    }
}
