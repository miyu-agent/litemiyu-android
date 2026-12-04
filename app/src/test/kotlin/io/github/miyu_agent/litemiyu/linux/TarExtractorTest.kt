package io.github.miyu_agent.litemiyu.linux

import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import java.nio.file.Files

/** 解包：每种条目落到磁盘上的样子、权限位、安全（绝对路径、`..`、经符号链接逃出去）、上限、硬链接退回拷贝、取消。 */
class TarExtractorTest {
    private val base: File = Files.createTempDirectory("lma-tar").toFile().canonicalFile
    private val root = File(base, "root").apply { mkdirs() }
    private val outside = File(base, "outside").apply { mkdirs() }

    @After
    fun tearDown() {
        NioFs().deleteTree(base)
    }

    private fun extract(tar: ByteArray, fs: NioFs = NioFs(), limits: TarLimits = TarLimits(1000, 1 shl 20), cancel: () -> Boolean = { false }): TarStats =
        TarExtractor(RootedTree(root, fs), fs, limits, cancel).extract(ByteArrayInputStream(tar))

    @Test
    fun everyKindLandsOnDisk() {
        val fs = NioFs()
        val stats = extract(
            TarWriter()
                .dir("./")
                .dir("./etc/")
                .file("./etc/motd", "欢迎 🐧\n")
                .file("bin/busybox", "#!fake", mode = 0x1ed)
                .symlink("bin/sh", "/bin/busybox")
                .symlink("etc/rel", "../bin")
                .hardlink("etc/motd.hard", "etc/motd")
                .header("dev/null", '3', 0)
                .header("dev/fifo", '6', 0)
                .end(),
            fs,
        )
        assertEquals("欢迎 🐧\n", File(root, "etc/motd").readText())
        assertEquals("/bin/busybox", fs.readlink(File(root, "bin/sh")))
        assertEquals("../bin", fs.readlink(File(root, "etc/rel")))
        assertEquals("欢迎 🐧\n", File(root, "etc/motd.hard").readText())
        assertEquals(
            Files.getAttribute(File(root, "etc/motd").toPath(), "unix:ino"),
            Files.getAttribute(File(root, "etc/motd.hard").toPath(), "unix:ino"),
        )
        assertEquals(2L, stats.skipped)
        assertEquals(0L, stats.symlinkedLinks)
        assertEquals(9L, stats.entries)
        assertFalse(File(root, "dev/null").exists())
        assertEquals(0x1ed, NioFs.modeOf(File(root, "bin/busybox")))
    }

    @Test
    fun specialBitsAreDroppedAndDirectoriesKeepOwnerRwx() {
        val fs = NioFs()
        extract(
            TarWriter()
                .file("usr/bin/su", "su", mode = 0xded) // 06755
                .dir("tmp/", mode = 0x3ff) // 01777
                .dir("locked/", mode = 0x16d) // 0555
                .file("locked/inside", "还能写进来")
                .end(),
            fs,
        )
        assertEquals(0x1ed, fs.modes[File(root, "usr/bin/su").path])
        assertEquals(0x1ff, fs.modes[File(root, "tmp").path])
        assertEquals(0x1ed, fs.modes[File(root, "locked").path]) // 0555 | 0700
        assertEquals("还能写进来", File(root, "locked/inside").readText())
    }

    @Test
    fun absoluteAndDotDotPathsAreRefused() {
        for (bad in listOf("/etc/passwd", "../outside/x", "etc/../../outside/x", "a/..")) {
            assertThrows(bad, UnsafePathException::class.java) { extract(TarWriter().file(bad, "坏").end()) }
        }
        assertThrows(UnsafePathException::class.java) { extract(TarWriter().hardlink("h", "../outside/secret").end()) }
        assertThrows(UnsafePathException::class.java) { extract(TarWriter().hardlink("h", "/etc/passwd").end()) }
        assertEquals(0, outside.list()!!.size)
    }

    @Test
    fun writingThroughASymbolicLinkIsRefused() {
        // 先放一个指到外面的链接，再往「链接/文件」里写：不许经链接写出去。
        for (target in listOf(outside.path, "../outside", "../../${base.name}/outside")) {
            NioFs().deleteTree(root)
            root.mkdirs()
            val tar = TarWriter().symlink("escape", target).file("escape/pwned", "😈").end()
            assertThrows(target, UnsafePathException::class.java) { extract(tar) }
            assertFalse(File(outside, "pwned").exists())
        }
        // 目录换成链接的写法也一样
        NioFs().deleteTree(root)
        root.mkdirs()
        val tar = TarWriter().dir("etc/").symlink("etc", outside.path).dir("etc/sub/").end()
        assertThrows(UnsafePathException::class.java) { extract(tar) }
        assertEquals(0, outside.list()!!.size)
    }

    @Test
    fun anExistingLinkAtTheLastSegmentIsReplacedNotFollowed() {
        val victim = File(outside, "victim").apply { writeText("原样") }
        val fs = NioFs()
        extract(TarWriter().symlink("etc/resolv.conf", victim.path).file("etc/resolv.conf", "nameserver 1.1.1.1\n").end(), fs)
        assertEquals("原样", victim.readText())
        assertFalse(fs.isSymlink(File(root, "etc/resolv.conf")))
        assertEquals("nameserver 1.1.1.1\n", File(root, "etc/resolv.conf").readText())
    }

    @Test
    fun hardLinkFallsBackToARelativeSymbolicLink() {
        // 设备上应用进程里 link() 一律被拒：退回指向第一份的相对符号链接，不拷，不多占空间。
        val fs = NioFs(hardlinks = false)
        val tool = ByteArray(100_000).also { java.util.Random(7).nextBytes(it) }
        val stats = extract(
            TarWriter()
                .file("usr/lib/cargo/bin/coreutils", tool, mode = 0xded) // 06755：setuid、setgid 照样去掉
                .hardlink("usr/bin/ls", "usr/lib/cargo/bin/coreutils", mode = 0xded)
                .hardlink("usr/lib/cargo/bin/cat", "usr/lib/cargo/bin/coreutils")
                .hardlink("bin/文件 ✨", "usr/lib/cargo/bin/coreutils")
                .symlink("bin/ln", "tool")
                .hardlink("bin/ln2", "bin/ln")
                .end(),
            fs,
            limits = TarLimits(100, 150_000), // 拷四份会超过字节上限
        )
        assertEquals(4L, stats.symlinkedLinks)
        assertEquals(100_000L, stats.bytes)
        assertEquals("../lib/cargo/bin/coreutils", fs.readlink(File(root, "usr/bin/ls")))
        assertEquals("coreutils", fs.readlink(File(root, "usr/lib/cargo/bin/cat")))
        assertEquals("../usr/lib/cargo/bin/coreutils", fs.readlink(File(root, "bin/文件 ✨")))
        assertEquals("ln", fs.readlink(File(root, "bin/ln2")))
        for (name in listOf("usr/bin/ls", "usr/lib/cargo/bin/cat", "bin/文件 ✨")) {
            assertTrue(name, fs.isSymlink(File(root, name)))
            assertArrayEquals(name, tool, File(root, name).readBytes())
        }
        assertEquals(0x1ed, fs.modes[File(root, "usr/lib/cargo/bin/coreutils").path])
        assertEquals(100_000L, NioFs().treeBytes(root))
    }

    @Test
    fun relativePathsBetweenLinkAndTarget() {
        assertEquals("../lib/x", TarExtractor.relative(listOf("usr", "bin", "y"), listOf("usr", "lib", "x")))
        assertEquals("x", TarExtractor.relative(listOf("a", "y"), listOf("a", "x")))
        assertEquals("a/b/x", TarExtractor.relative(listOf("y"), listOf("a", "b", "x")))
        assertEquals("../../x", TarExtractor.relative(listOf("a", "b", "y"), listOf("x")))
        // 目标的文件名和链接的目录同名时不能算进公共部分
        assertEquals("../a", TarExtractor.relative(listOf("a", "y"), listOf("a")))
    }

    @Test
    fun hardLinkToAMissingFileOrThroughALinkIsAnError() {
        assertThrows(TarException::class.java) { extract(TarWriter().hardlink("h", "nope").end()) }
        File(outside, "secret").writeText("秘密")
        val tar = TarWriter().symlink("out", outside.path).hardlink("h", "out/secret").end()
        assertThrows(UnsafePathException::class.java) { extract(tar) }
        assertFalse(File(root, "h").exists())
    }

    @Test
    fun entryAndByteLimitsStopABomb() {
        val many = TarWriter().apply { repeat(20) { file("f$it", "") } }.end()
        assertThrows(TarException::class.java) { extract(many, limits = TarLimits(10, 1 shl 20)) }
        val big = TarWriter().file("zeros", ByteArray(300_000)).end()
        assertThrows(TarException::class.java) { extract(big, limits = TarLimits(10, 200_000)) }
        // 照表里「解开大约多大」定的上限：四倍加 64 MB，条目至少两万
        val limits = TarLimits.forUnpacked(11_000_000)
        assertEquals(11_000_000L * 4 + (64L shl 20), limits.maxBytes)
        assertEquals(42_968L, limits.maxEntries)
        assertEquals(20_000L, TarLimits.forUnpacked(1000).maxEntries)
    }

    @Test
    fun cancelStopsBetweenEntries() {
        var seen = 0
        val tar = TarWriter().file("a", "一").file("b", "二").file("c", "三").end()
        val fs = NioFs()
        assertThrows(CancelledException::class.java) {
            TarExtractor(RootedTree(root, fs), fs, TarLimits(100, 1 shl 20), cancelled = { seen++ >= 2 }).extract(ByteArrayInputStream(tar))
        }
        assertTrue(File(root, "a").exists())
        assertFalse(File(root, "c").exists())
    }

    @Test
    fun aFileCannotReplaceADirectory() {
        assertThrows(UnsafePathException::class.java) { extract(TarWriter().dir("etc/").file("etc/x", "").file("etc", "😶").end()) }
    }
}
