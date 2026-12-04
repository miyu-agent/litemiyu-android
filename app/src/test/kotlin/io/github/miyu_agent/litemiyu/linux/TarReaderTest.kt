package io.github.miyu_agent.litemiyu.linux

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.EOFException

/** 读 tar 的各种写法：每种条目类型、ustar 的 prefix、GNU 长名、pax、base-256 的大小、坏的头。 */
class TarReaderTest {
    private fun read(bytes: ByteArray): List<Pair<TarEntry, String>> {
        val reader = TarReader(ByteArrayInputStream(bytes))
        val out = ArrayList<Pair<TarEntry, String>>()
        while (true) {
            val entry = reader.next() ?: break
            out += entry to reader.data.readBytes().toString(Charsets.UTF_8)
        }
        return out
    }

    @Test
    fun everyEntryTypeComesOutWithItsFields() {
        val tar = TarWriter()
            .dir("etc/", mode = 0x1ed)
            .file("etc/motd", "你好，Linux 🐧\n", mode = 0x1a4)
            .symlink("bin/sh", "/bin/busybox")
            .hardlink("etc/motd2", "etc/motd")
            .header("dev/null", '3', 0)
            .header("dev/sda", '4', 0)
            .header("run/fifo", '6', 0)
            .file("old-style", "x".toByteArray(), flag = '\u0000')
            .file("contiguous", "y".toByteArray(), flag = '7')
            .end()
        val entries = read(tar)
        assertEquals(
            listOf("DIRECTORY etc/", "FILE etc/motd", "SYMLINK bin/sh", "HARDLINK etc/motd2", "DEVICE dev/null", "DEVICE dev/sda",
                "FIFO run/fifo", "FILE old-style", "FILE contiguous"),
            entries.map { "${it.first.type} ${it.first.path}" },
        )
        assertEquals("你好，Linux 🐧\n", entries[1].second)
        assertEquals("你好，Linux 🐧\n".toByteArray().size.toLong(), entries[1].first.size)
        assertEquals(0x1a4, entries[1].first.mode)
        assertEquals("/bin/busybox", entries[2].first.link)
        assertEquals("etc/motd", entries[3].first.link)
        assertEquals("y", entries[8].second)
    }

    @Test
    fun ustarPrefixIsJoinedButGnuHeadersIgnoreIt() {
        val longDir = "usr/share/" + "很长的目录".repeat(5)
        val tar = TarWriter()
            .header("文件.txt", '0', 0, prefix = longDir)
            .header("gnu-name", '0', 0, gnu = true)
            .end()
        assertEquals(listOf("$longDir/文件.txt", "gnu-name"), read(tar).map { it.first.path })
    }

    @Test
    fun gnuLongNameAndLongLinkApplyToTheNextEntryOnly() {
        val name = "usr/lib/" + "名字😀".repeat(40) + "/file"
        val target = "/opt/" + "目标".repeat(60)
        val tar = TarWriter()
            .gnuLong('L', name).gnuLong('K', target)
            .header("truncated", '2', 0, link = "short", gnu = true)
            .file("next", "after")
            .end()
        val entries = read(tar)
        assertEquals(name, entries[0].first.path)
        assertEquals(target, entries[0].first.link)
        assertEquals("next", entries[1].first.path)
        assertEquals("", entries[1].first.link)
    }

    @Test
    fun paxLocalOverridesPathLinkAndSizeAndGlobalStays() {
        val content = "pax 的内容 🎉"
        val bytes = content.toByteArray()
        val tar = TarWriter()
            .pax(mapOf("comment" to "ignored", "linkpath" to "全局目标"), global = true)
            .pax(mapOf("path" to "路径/很长的 pax 名字 ✨", "size" to bytes.size.toString()))
            // 头里写的大小是错的（0），pax 的 size 盖过它
            .header("short", '0', 0)
            .data(bytes)
            .header("link", '2', 0)
            .end()
        val entries = read(tar)
        assertEquals("路径/很长的 pax 名字 ✨", entries[0].first.path)
        assertEquals(content, entries[0].second)
        assertEquals("link", entries[1].first.path)
        assertEquals("全局目标", entries[1].first.link)
    }

    @Test
    fun base256SizeIsRead() {
        val bytes = ByteArray(1000) { (it % 251).toByte() }
        val tar = TarWriter().header("big", '0', 0, sizeField = TarWriter.base256(1000)).data(bytes).end()
        val reader = TarReader(ByteArrayInputStream(tar))
        assertEquals(1000L, reader.next()!!.size)
        assertEquals(bytes.toList(), reader.data.readBytes().toList())
        assertNull(reader.next())
    }

    @Test
    fun unreadDataIsSkippedByNext() {
        val tar = TarWriter().file("a", ByteArray(3000) { 1 }).file("b", "二").end()
        val reader = TarReader(ByteArrayInputStream(tar))
        assertEquals("a", reader.next()!!.path)
        assertEquals("b", reader.next()!!.path)
        assertEquals("二", reader.data.readBytes().toString(Charsets.UTF_8))
    }

    @Test
    fun badChecksumUnknownTypeAndTruncationAreErrors() {
        assertThrows(TarException::class.java) { read(TarWriter().header("x", '0', 0, badChecksum = true).end()) }
        assertThrows(TarException::class.java) { read(TarWriter().header("sparse", 'S', 0).end()) }
        val cut = TarWriter().file("a", ByteArray(2000)).raw().copyOf(1024)
        assertThrows(EOFException::class.java) { read(cut) }
        assertThrows(EOFException::class.java) { read(ByteArray(100)) }
    }

    @Test
    fun hugeMetadataEntryIsRefused() {
        val tar = TarWriter().header("././@LongLink", 'L', 5_000_000L, gnu = true).end()
        assertThrows(TarException::class.java) { read(tar) }
    }

    @Test
    fun badPaxRecordIsAnError() {
        val tar = TarWriter().header("PaxHeaders/x", 'x', 8).data("99 a=b\n\u0000".toByteArray()).file("f", "").end()
        assertThrows(TarException::class.java) { read(tar) }
    }

    @Test
    fun emptyArchiveHasNoEntries() {
        assertEquals(emptyList<Any>(), read(TarWriter().end()))
        assertEquals(emptyList<Any>(), read(ByteArray(0)))
    }
}
