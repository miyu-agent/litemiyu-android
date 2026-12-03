package io.github.miyu_agent.litemiyu.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 附件的几条规矩：降采样、缩放、显示的档、文件名、重名、文字类的小文件、大小的写法。 */
class AttachRulesTest {
    @Test
    fun sampleSizeKeepsTheLongSideAtLeastTheTarget() {
        assertEquals(1, AttachRules.sampleSize(1600, 1200, 2048))
        assertEquals(1, AttachRules.sampleSize(4000, 3000, 2048)) // 4000/2 = 2000 < 2048
        assertEquals(2, AttachRules.sampleSize(8000, 6000, 2048)) // 8000/4 = 2000 < 2048，8000/2 = 4000 ≥ 2048
        assertEquals(4, AttachRules.sampleSize(3000, 4000, 512))
        assertEquals(1, AttachRules.sampleSize(0, 0, 512))
    }

    @Test
    fun fitWithinScalesTheLongSideDown() {
        assertEquals(1600 to 1200, AttachRules.fitWithin(1600, 1200, 2048))
        assertEquals(2048 to 1536, AttachRules.fitWithin(4000, 3000, 2048))
        assertEquals(1152 to 2048, AttachRules.fitWithin(2250, 4000, 2048))
        assertEquals(2048 to 1, AttachRules.fitWithin(10000, 2, 2048))
    }

    @Test
    fun bucketsArePowersOfTwoBetween128And2048() {
        assertEquals(128, AttachRules.bucket(10))
        assertEquals(256, AttachRules.bucket(216))
        assertEquals(1024, AttachRules.bucket(660))
        assertEquals(2048, AttachRules.bucket(2388))
    }

    @Test
    fun safeNamesDropSeparatorsAndKeepChineseAndEmoji() {
        assertEquals("报告 🙂 终稿.pdf", AttachRules.safeName(" 报告 🙂 终稿.pdf "))
        assertEquals("a b.txt", AttachRules.safeName("a/ b.txt"))
        assertEquals("file", AttachRules.safeName("../"))
        assertEquals("file", AttachRules.safeName("\u0000\u0001"))
        val long = "长".repeat(150) + ".md"
        val cut = AttachRules.safeName(long)
        assertTrue(cut.endsWith(".md"))
        assertTrue(cut.toByteArray().size <= 200)
    }

    @Test
    fun uniqueNamesGetANumberBeforeTheExtension() {
        val taken = setOf("报告.pdf", "报告 (2).pdf", "README")
        assertEquals("报告 (3).pdf", AttachRules.uniqueName("报告.pdf", taken::contains))
        assertEquals("README (2)", AttachRules.uniqueName("README", taken::contains))
        assertEquals("新的.txt", AttachRules.uniqueName("新的.txt", taken::contains))
        assertEquals(".bashrc (2)", AttachRules.uniqueName(".bashrc") { it == ".bashrc" })
    }

    @Test
    fun smallUtf8TextIsEmbeddedAndBinaryIsNot() {
        assertEquals("第一行🙂\n二\tx", AttachRules.textOrNull("﻿第一行🙂\n二\tx".toByteArray()))
        assertNull(AttachRules.textOrNull(byteArrayOf(0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte(), 0, 0)))
        assertNull(AttachRules.textOrNull(byteArrayOf(0xE4.toByte(), 0xB8.toByte()))) // 截断的 UTF-8
        assertNull(AttachRules.textOrNull("a\u0000b".toByteArray()))
        assertNull(AttachRules.textOrNull(ByteArray(AttachRules.EMBED_MAX + 1) { 'a'.code.toByte() }))
        assertEquals(AttachRules.EMBED_MAX, AttachRules.textOrNull(ByteArray(AttachRules.EMBED_MAX) { 'a'.code.toByte() })?.length)
    }

    @Test
    fun sizesAreWrittenInBinaryUnits() {
        assertEquals("512 B", AttachRules.sizeLabel(512))
        assertEquals("34 KB", AttachRules.sizeLabel(34 * 1024 + 100))
        assertEquals("1.2 MB", AttachRules.sizeLabel(1_258_291))
        assertEquals("50 MB", AttachRules.sizeLabel(50L * 1024 * 1024))
        assertEquals("3 GB", AttachRules.sizeLabel(3L * 1024 * 1024 * 1024))
    }
}
