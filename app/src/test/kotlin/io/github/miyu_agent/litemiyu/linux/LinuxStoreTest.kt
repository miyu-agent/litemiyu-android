package io.github.miyu_agent.litemiyu.linux

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** 管理：列出状态（没装、下了一部分、装好了和占多大）、删（不跟符号链接）、正在用的。 */
class LinuxStoreTest {
    private val f = LinuxFixture()
    private val archive = "包".toByteArray()
    private val table = f.table(archive)
    private val store = LinuxStore(f.layout, table, f.fs, now = { 42L })
    private val outside = File(f.base, "outside").apply { mkdirs() }

    @After
    fun tearDown() = f.close()

    /** 造一个装好了的：几个文件、一个指到外面的符号链接、一个指到外面大文件的符号链接，加标记。 */
    private fun fakeInstalled() {
        val root = f.layout.root("demo")
        File(root, "etc").mkdirs()
        File(root, "etc/os-release").writeText("演示 🐧") // 10 字节
        File(root, "bin").mkdirs()
        File(root, "bin/busybox").writeBytes(ByteArray(1000))
        File(outside, "big").writeBytes(ByteArray(50_000))
        File(outside, "keep-我").writeText("别删")
        f.fs.symlink(outside.path, File(root, "out"))
        f.fs.symlink(File(outside, "big").path, File(root, "bin/big"))
        f.layout.writeMarker("demo", Installed("1.2.3", "ab".repeat(32), 7L))
    }

    @Test
    fun notInstalledPartialAndReady() {
        val state = store.list().single()
        assertEquals("demo", state.distro.id)
        assertTrue(state.status is DistroStatus.NotInstalled)
        assertFalse(state.active)

        f.layout.dir.mkdirs()
        val sha = DownloaderTest.sha256(archive)
        f.layout.part("demo", sha).writeBytes(ByteArray(2))
        val partial = store.list().single().status as DistroStatus.Partial
        assertEquals(2L, partial.bytes)
        assertEquals(archive.size.toLong(), partial.total)

        fakeInstalled()
        val ready = store.list().single().status as DistroStatus.Ready
        assertEquals("1.2.3", ready.installed.version)
        assertEquals(7L, ready.installed.installedAt)
        // 实际占的块（h68 起；原来是文件大小之和）：符号链接不跟，比文件大小之和多（块的零头、目录本身）
        assertEquals(f.fs.diskBytes(f.layout.root("demo")), ready.bytes)
        assertTrue(ready.bytes > "演示 🐧".toByteArray().size + 1000L)
    }

    @Test
    fun aRootWithoutMarkerIsNotInstalled() {
        fakeInstalled()
        f.layout.marker("demo").delete()
        assertTrue(store.list().single().status is DistroStatus.NotInstalled)
        assertNull(store.installed("demo"))
    }

    @Test
    fun deleteRemovesEverythingButNeverFollowsLinks() {
        fakeInstalled()
        f.layout.part("demo", "c".repeat(64)).writeText("半截")
        f.layout.staging("demo").mkdirs()
        store.setActive("demo")
        assertEquals("demo", store.active())
        assertTrue(store.list().single().active)

        store.delete("demo")
        assertFalse(f.layout.root("demo").exists())
        assertFalse(f.layout.staging("demo").exists())
        assertFalse(f.layout.marker("demo").exists())
        assertEquals(emptyList<File>(), f.layout.parts("demo"))
        assertEquals(emptyList<File>(), f.layout.trashes())
        assertNull(store.active())
        assertFalse(f.layout.active.exists())
        assertEquals("别删", File(outside, "keep-我").readText())
        assertEquals(50_000L, File(outside, "big").length())
        assertTrue(store.list().single().status is DistroStatus.NotInstalled)
    }

    @Test
    fun listFinishesAnInterruptedDelete() {
        val trash = f.layout.trash("demo", 1L)
        File(trash, "usr/bin").mkdirs()
        File(trash, "usr/bin/x").writeText("删到一半")
        f.fs.symlink(outside.path, File(trash, "link"))
        File(outside, "keep").writeText("留着")
        // 删到一半的目录可能没有写权限
        Files.setPosixFilePermissions(File(trash, "usr/bin").toPath(), NioFs.permissions(0x16d))
        store.list()
        assertFalse(trash.exists())
        assertEquals("留着", File(outside, "keep").readText())
    }

    @Test
    fun activeMustBeInstalledAndKnown() {
        assertThrows(IllegalArgumentException::class.java) { store.setActive("demo") }
        assertThrows(IllegalArgumentException::class.java) { store.setActive("nope") }
        fakeInstalled()
        store.setActive("demo")
        assertEquals("demo", store.active())
        // 标记没了（例如别的线程删了）：不再算正在用的
        f.layout.marker("demo").delete()
        assertNull(store.active())
        // 文件里写着表里没有的编号
        f.layout.writeSmall(f.layout.active, "gone\n")
        assertNull(store.active())
        store.clearActive()
        assertFalse(f.layout.active.exists())
    }

    @Test
    fun partsOfAnotherIdWithTheSamePrefixAreNotMine() {
        f.layout.dir.mkdirs()
        File(f.layout.dir, "demo-edge.${"d".repeat(16)}.part").writeText("别人的")
        File(f.layout.dir, "demo.${"e".repeat(16)}.part").writeText("我的")
        assertEquals(listOf("demo.${"e".repeat(16)}.part"), f.layout.parts("demo").map { it.name })
    }
}
