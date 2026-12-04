package io.github.miyu_agent.litemiyu.linux

import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Random

/** 安装器：从本机服务器下、解、写初始化文件、改名、写标记；失败的各种原因；取消以后接着装。 */
class LinuxInstallerTest {
    private val f = LinuxFixture()

    @After
    fun tearDown() = f.close()

    private val rootfs = TarWriter()
        .dir("./")
        .dir("./etc/")
        .symlink("./etc/resolv.conf", "../run/systemd/resolve/stub-resolv.conf")
        .file("./etc/os-release", "NAME=\"演示 Linux\"\nPRETTY_NAME=\"Demo 🐧\"\n")
        .file("./bin/busybox", "#!busybox", mode = 0x1ed)
        .symlink("./bin/sh", "/bin/busybox")
        .hardlink("./bin/ash", "bin/busybox", mode = 0x1ed)
        .header("./dev/null", '3', 0)
        .end()

    private fun ok(result: InstallResult): Installed {
        if (result is InstallResult.Failed) throw AssertionError("${result.kind}: ${result.detail}")
        return (result as InstallResult.Done).installed
    }

    private fun failed(result: InstallResult): InstallResult.Failed {
        assertTrue("expected a failure, got $result", result is InstallResult.Failed)
        return result as InstallResult.Failed
    }

    @Test
    fun installsUnpacksWritesInitFilesAndMarks() {
        val gz = f.publish(rootfs)
        val profile = JSONObject().put("path", "etc/profile.d/litemiyu.sh").put("text", "# 小美的环境 ✨\nexport X=1\n").put("mode", "755")
        val table = f.table(gz, files = JSONArray().put(profile))
        f.layout.dir.mkdirs()
        val stale = f.layout.part("demo", "0".repeat(64)).apply { writeText("旧版本的半截") }
        val stages = ArrayList<String>()
        val installed = ok(
            f.installer(table).install("demo", f.server.base, { p -> stages += p.javaClass.simpleName }, Cancel(), listOf("10.0.2.3", "bad;rm -rf", "fe80::1%wlan0")),
        )
        assertEquals("1.2.3", installed.version)
        assertEquals(DownloaderTest.sha256(gz), installed.sha256)
        assertEquals(1_764_806_400_000L, installed.installedAt)

        val root = f.layout.root("demo")
        assertEquals("nameserver 10.0.2.3\nnameserver fe80::1%wlan0\n", File(root, "etc/resolv.conf").readText())
        assertFalse(f.fs.isSymlink(File(root, "etc/resolv.conf")))
        assertFalse(File(root, "run").exists())
        assertEquals(InitFiles.HOSTS, File(root, "etc/hosts").readText())
        assertEquals("# 小美的环境 ✨\nexport X=1\n", File(root, "etc/profile.d/litemiyu.sh").readText())
        assertEquals(0x1ed, NioFs.modeOf(File(root, "etc/profile.d/litemiyu.sh")))
        assertEquals("#!busybox", File(root, "bin/ash").readText())
        assertTrue(f.fs.isSymlink(File(root, "bin/sh")))

        assertEquals(installed.sha256, f.layout.readMarker("demo")!!.sha256)
        assertFalse(f.layout.staging("demo").exists())
        assertFalse(f.layout.part("demo", installed.sha256).exists())
        assertFalse(stale.exists())
        assertEquals("Download", stages.first())
        assertTrue(stages.contains("Unpack"))
        assertEquals("Finish", stages.last())
        assertEquals(listOf("${LinuxFixture.PATH} -"), f.server.requests)

        // 再装一遍：已经装好了，不下载，交回原来的记录
        val again = ok(f.installer(table, now = 1L).install("demo", f.server.base, {}, Cancel()))
        assertEquals(1_764_806_400_000L, again.installedAt)
        assertEquals(1, f.server.requests.size)
    }

    @Test
    fun noDnsGivenUsesTheFallback() {
        val table = f.table(f.publish(rootfs))
        ok(f.installer(table).install("demo", f.server.base, {}, Cancel()))
        assertEquals("nameserver 8.8.8.8\nnameserver 1.1.1.1\n", File(f.layout.root("demo"), "etc/resolv.conf").readText())
    }

    @Test
    fun unsupportedFormatFailsBeforeDownloading() {
        val table = f.table(f.publish(rootfs), format = "tar.xz")
        val r = failed(f.installer(table).install("demo", f.server.base, {}, Cancel()))
        assertEquals(FailureKind.UNSUPPORTED_FORMAT, r.kind)
        assertTrue(r.detail, r.detail.contains("tar.xz"))
        assertEquals(emptyList<String>(), f.server.requests)
    }

    @Test
    fun anAbiWithoutADownloadIsUnavailable() {
        val table = f.table(f.publish(rootfs))
        val pending = failed(f.installer(table, abis = listOf("arm64-v8a")).install("demo", f.server.base, {}, Cancel()))
        assertEquals(FailureKind.UNAVAILABLE, pending.kind)
        assertTrue(pending.detail, pending.detail.endsWith("yet"))
        val none = failed(f.installer(table, abis = listOf("armeabi-v7a")).install("demo", f.server.base, {}, Cancel()))
        assertEquals(FailureKind.UNAVAILABLE, none.kind)
        assertFalse(none.detail.endsWith("yet"))
    }

    @Test
    fun notEnoughSpaceFailsBeforeDownloading() {
        val table = f.table(f.publish(rootfs))
        val r = failed(f.installer(table, free = 1000).install("demo", f.server.base, {}, Cancel()))
        assertEquals(FailureKind.NO_SPACE, r.kind)
        assertEquals(emptyList<String>(), f.server.requests)
    }

    @Test
    fun wrongChecksumFails() {
        val table = f.table(f.publish(rootfs), sha = "a".repeat(64))
        assertEquals(FailureKind.CHECKSUM, failed(f.installer(table).install("demo", f.server.base, {}, Cancel())).kind)
        assertFalse(f.layout.root("demo").exists())
    }

    @Test
    fun brokenArchivesFailAsUnpackErrors() {
        val garbage = "这不是 gzip 😵".toByteArray()
        f.server.files[LinuxFixture.PATH] = garbage
        val r = failed(f.installer(f.table(garbage)).install("demo", f.server.base, {}, Cancel()))
        assertEquals(FailureKind.UNPACK, r.kind)

        val evil = f.publish(TarWriter().file("../escape", "坏").end())
        val e = failed(f.installer(f.table(evil)).install("demo", f.server.base, {}, Cancel()))
        assertEquals(FailureKind.UNPACK, e.kind)
        assertTrue(e.detail, e.detail.contains("unsafe path"))
        assertFalse(File(f.layout.dir, "escape").exists())
        assertFalse(f.layout.root("demo").exists())
    }

    @Test
    fun cancelWhileUnpackingThenInstallAgainReusesTheDownload() {
        val table = f.table(f.publish(rootfs))
        val cancel = Cancel()
        val first = failed(f.installer(table).install("demo", f.server.base, { if (it is InstallProgress.Unpack) cancel.cancel() }, cancel))
        assertEquals(FailureKind.CANCELLED, first.kind)
        assertTrue(f.layout.staging("demo").isDirectory)
        assertFalse(f.layout.root("demo").exists())
        // 留一个上次解到一半的文件，确认重解前整个删掉了
        File(f.layout.staging("demo"), "leftover-残留").writeText("x")

        ok(f.installer(table).install("demo", f.server.base, {}, Cancel()))
        assertEquals(1, f.server.requests.size)
        assertFalse(File(f.layout.root("demo"), "leftover-残留").exists())
        assertFalse(f.layout.staging("demo").exists())
    }

    @Test
    fun cancelWhileDownloadingThenInstallAgainResumes() {
        // 随机的内容压不小，下载分好几块，取消时还没下完
        val big = TarWriter().file("usr/share/big", ByteArray(600_000).also { Random(42).nextBytes(it) }).end()
        val table = f.table(f.publish(big))
        val cancel = Cancel()
        val r = failed(
            f.installer(table).install("demo", f.server.base, { if (it is InstallProgress.Download && it.done > 0) cancel.cancel() }, cancel),
        )
        assertEquals(FailureKind.CANCELLED, r.kind)
        ok(f.installer(table).install("demo", f.server.base, {}, Cancel()))
        assertEquals(2, f.server.requests.size)
        assertTrue(f.server.requests.last(), f.server.requests.last().contains("bytes="))
    }

    @Test
    fun aRootWithoutMarkerIsReplaced() {
        val table = f.table(f.publish(rootfs))
        File(f.layout.root("demo"), "junk").apply { parentFile!!.mkdirs(); writeText("没装完的") }
        ok(f.installer(table).install("demo", f.server.base, {}, Cancel()))
        assertFalse(File(f.layout.root("demo"), "junk").exists())
        assertTrue(File(f.layout.root("demo"), "bin/busybox").isFile)
    }
}
