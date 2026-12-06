package io.github.miyu_agent.litemiyu.media

import io.github.miyu_agent.litemiyu.media.Incoming.Piece
import io.github.miyu_agent.litemiyu.media.Incoming.Source
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 粘贴、输入法送图、拖进来的东西怎么落；分享、拖进来的字怎么接在输入框后面。 */
class IncomingTest {
    @Test
    fun picturesGoToTheTrayAndOtherAddressesAreCopiedAsFiles() {
        val plan = Incoming.plan(
            Source.PASTE,
            listOf(
                Piece("content://a/截图 😀.png", "image/png", null),
                Piece("content://a/报告.pdf", "application/pdf", null),
                Piece("content://a/表情.gif", "image/gif", null),
                Piece("content://a/图.svg", "image/svg+xml", null),
            ),
        )
        assertEquals(listOf("content://a/截图 😀.png", "content://a/表情.gif"), plan.pictures)
        assertEquals(listOf("content://a/报告.pdf", "content://a/图.svg"), plan.files)
        assertNull(plan.append)
        assertFalse(plan.leaveText)
    }

    @Test
    fun withAnAddressTheTextThatCameAlongIsDroppedLikeTheTerminal() {
        // 终端：剪贴板里有图的不再读字；miyu-web：粘的是文件的 preventDefault，字不粘
        for (source in Source.entries) {
            val plan = Incoming.plan(source, listOf(Piece("content://x/1.jpg", "image/jpeg", null), Piece(null, null, "图片的说明 🙂")))
            assertEquals(listOf("content://x/1.jpg"), plan.pictures)
            assertNull(plan.append)
            assertFalse(plan.leaveText)
        }
    }

    @Test
    fun pastedAndTypedTextIsLeftToTheTextField() {
        for (source in listOf(Source.PASTE, Source.KEYBOARD)) {
            val plan = Incoming.plan(source, listOf(Piece<String>(null, null, "一段中文 和 emoji 😀")))
            assertTrue(plan.leaveText)
            assertTrue(plan.pictures.isEmpty() && plan.files.isEmpty())
            assertNull(plan.append)
        }
    }

    @Test
    fun droppedTextIsAppendedAfterWhatIsInTheBox() {
        val plan = Incoming.plan(Source.DROP, listOf(Piece<String>(null, null, "第一段"), Piece(null, null, "  "), Piece(null, null, "第二段 😀")))
        assertFalse(plan.leaveText)
        assertEquals("第一段\n第二段 😀", plan.append)
        val empty = Incoming.plan(Source.DROP, listOf(Piece<String>(null, null, " ")))
        assertNull(empty.append)
        assertFalse(empty.leaveText)
    }

    @Test
    fun picturesAreWhatTheAppCanDecodeOnThisVersion() {
        for (m in listOf("image/png", "image/jpeg", "IMAGE/JPEG", "image/gif", "image/webp", "image/bmp", "image/png; charset=binary")) {
            assertTrue(m, Incoming.isPicture(m, 24))
        }
        assertFalse(Incoming.isPicture("image/heic", 27))
        assertTrue(Incoming.isPicture("image/heic", 28))
        assertFalse(Incoming.isPicture("image/avif", 30))
        assertTrue(Incoming.isPicture("image/avif", 31))
        for (m in listOf(null, "image/svg+xml", "image/tiff", "image/*", "video/mp4", "text/plain", "application/octet-stream")) {
            assertFalse(m.toString(), Incoming.isPicture(m, 37))
        }
    }

    @Test
    fun aMissingTypeIsGuessedOnlyWhenTheDescriptionHasOneNonTextType() {
        assertEquals("image/gif", Incoming.fallbackType(listOf("image/gif")))
        assertEquals("image/png", Incoming.fallbackType(listOf("text/plain", "image/png", "image/png")))
        assertNull(Incoming.fallbackType(listOf("image/png", "application/pdf")))
        assertNull(Incoming.fallbackType(listOf("text/plain")))
        assertNull(Incoming.fallbackType(emptyList()))
    }

    @Test
    fun appendedTextStartsOnItsOwnLine() {
        assertEquals("分享的字 😀", Incoming.appendText("", "分享的字 😀"))
        assertEquals("分享的字", Incoming.appendText("  \n", "分享的字"))
        assertEquals("原来的\n分享的字", Incoming.appendText("原来的", "分享的字"))
        assertEquals("原来的\n分享的字", Incoming.appendText("原来的\n", "分享的字"))
    }

    private fun chars(n: Int, unit: String = "中") = unit.repeat(n)

    @Test
    fun longTextIsCountedInCodePointsAndTheLimitItselfStillPastesNormally() {
        val limit = Incoming.LONG_TEXT_CHARS
        assertFalse(Incoming.isLongText(""))
        assertFalse(Incoming.isLongText(chars(limit)))
        assertTrue(Incoming.isLongText(chars(limit + 1)))
        // 表情在 UTF-16 里占两个单位：按码点算，limit 个表情不算长（length 是两倍）、再多一个才算
        val emoji = "😀"
        assertEquals(2, emoji.length)
        assertFalse(Incoming.isLongText(chars(limit, emoji)))
        assertTrue(Incoming.isLongText(chars(limit + 1, emoji)))
        // 中文、英文、换行混排
        assertTrue(Incoming.isLongText("第1行：中文 English 😀\n".repeat(limit / 10)))
    }

    @Test
    fun longPastedOrDroppedTextBecomesAFileInsteadOfGoingIntoTheBox() {
        val long = "很长的一段 text 😀 ".repeat(Incoming.LONG_TEXT_CHARS / 10)
        assertTrue(Incoming.isLongText(long))
        for (source in Source.entries) {
            val plan = Incoming.plan(source, listOf(Piece<String>(null, null, long)))
            assertEquals(long, plan.asFile)
            assertFalse(plan.leaveText)
            assertNull(plan.append)
            assertTrue(plan.pictures.isEmpty() && plan.files.isEmpty())
        }
        // 分成几段交来的合起来算（用换行连，一个字不少）
        val half = "中文😀".repeat(Incoming.LONG_TEXT_CHARS / 4)
        val plan = Incoming.plan(Source.PASTE, listOf(Piece<String>(null, null, half), Piece(null, null, half)))
        assertEquals(half + "\n" + half, plan.asFile)
    }

    @Test
    fun shortTextAndTextWithAnAddressAreUnchanged() {
        val short = chars(Incoming.LONG_TEXT_CHARS)
        assertTrue(Incoming.plan(Source.PASTE, listOf(Piece<String>(null, null, short))).leaveText)
        assertNull(Incoming.plan(Source.PASTE, listOf(Piece<String>(null, null, short))).asFile)
        assertEquals(short, Incoming.plan(Source.DROP, listOf(Piece<String>(null, null, short))).append)
        // 带地址的：字不要（照终端），再长也不转成附件
        val withPicture = Incoming.plan(Source.PASTE, listOf(Piece("content://x/1.png", "image/png", null), Piece(null, null, chars(Incoming.LONG_TEXT_CHARS * 2))))
        assertNull(withPicture.asFile)
        assertEquals(listOf("content://x/1.png"), withPicture.pictures)
    }

    @Test
    fun pastedNameIsTheDeviceTimeWithoutALanguage() {
        val at = java.util.Calendar.getInstance().apply { clear(); set(2026, java.util.Calendar.DECEMBER, 7, 9, 5, 3) }
        assertEquals("pasted-20261207-090503.txt", Incoming.pastedName(at))
        val late = java.util.Calendar.getInstance().apply { clear(); set(2027, java.util.Calendar.JANUARY, 1, 23, 59, 59) }
        assertEquals("pasted-20270101-235959.txt", Incoming.pastedName(late))
    }
}
