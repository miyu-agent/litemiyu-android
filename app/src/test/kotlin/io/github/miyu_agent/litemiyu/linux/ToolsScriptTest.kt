package io.github.miyu_agent.litemiyu.linux

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 装 Python 和 git 的那一段 shell、读它的输出、认失败的原因。 */
class ToolsScriptTest {
    private val start = ToolsScript.Step(ToolsStage.INDEX, null, null)

    @Test
    fun scriptsForAptAndApkOnly() {
        val apt = ToolsScript.script("apt")!!
        assertTrue(apt.startsWith("export DEBIAN_FRONTEND=noninteractive && dpkg --configure -a && "))
        assertTrue(apt.contains("APT::Status-Fd=1"))
        assertTrue(apt.contains("--no-install-recommends python3 python3-pip python3-venv git curl ca-certificates"))
        assertTrue(apt.endsWith("&& apt-get clean"))
        assertTrue(apt.contains("ca-certificates || dpkg --configure -a) && "))
        assertTrue(ToolsScript.script("apk")!!.contains("apk add --no-progress python3 py3-pip git curl ca-certificates"))
        assertNull(ToolsScript.script("pacman"))
        assertNull(ToolsScript.script("dnf"))
    }

    @Test
    fun aptStatusLinesGiveTheStageAndPercent() {
        var s = ToolsScript.parse(start, "Get:1 http://archive.ubuntu.com/ubuntu resolute InRelease [256 kB]")
        assertEquals(ToolsStage.INDEX, s.stage)
        assertEquals("Get:1 http://archive.ubuntu.com/ubuntu resolute InRelease [256 kB]", s.line)
        // 更新列表时的 dlstatus 不当下载软件包
        s = ToolsScript.parse(s, "dlstatus:1:12.5:Retrieving file 1 of 4")
        assertEquals(ToolsStage.INDEX, s.stage)
        s = ToolsScript.parse(s, ToolsScript.MARK_INSTALL)
        assertEquals(ToolsStage.DOWNLOAD, s.stage)
        s = ToolsScript.parse(s, "dlstatus:3:42.0:Retrieving file 3 of 57")
        assertEquals(ToolsStage.DOWNLOAD, s.stage)
        assertEquals(0.42f, s.fraction!!, 0.001f)
        assertEquals("Retrieving file 3 of 57", s.line)
        s = ToolsScript.parse(s, "pmstatus:python3.14:61.5:Unpacking python3.14 (amd64)")
        assertEquals(ToolsStage.INSTALL, s.stage)
        assertEquals(0.615f, s.fraction!!, 0.001f)
        // 装的时候又来一条下载的（apt 有时补下）：不退回去
        val again = ToolsScript.parse(s, "dlstatus:4:99:Retrieving file 4 of 57")
        assertEquals(s, again)
    }

    @Test
    fun apkCountsPackagesAndLongLinesAreClipped() {
        var s = ToolsScript.parse(start, ToolsScript.MARK_INSTALL)
        s = ToolsScript.parse(s, "( 3/25) Installing python3 (3.14.10-r0)")
        assertEquals(ToolsStage.INSTALL, s.stage)
        assertEquals(0.12f, s.fraction!!, 0.001f)
        s = ToolsScript.parse(s, "(25/25) Installing git (2.52.0-r0)")
        assertEquals(1f, s.fraction!!, 0.001f)
        // 空行不换；很长的一行截短（中文、表情不截坏）
        assertEquals(s, ToolsScript.parse(s, "   "))
        val long = ToolsScript.parse(s, "说明：🐧".repeat(60))
        val clipped = long.line!!
        assertTrue(clipped.length <= 200 && clipped.endsWith("…"))
        assertTrue(clipped.dropLast(1).last().let { !Character.isHighSurrogate(it) })
    }

    @Test
    fun failuresAreClassifiedFromTheOutput() {
        assertEquals(ToolsFailure.NETWORK, ToolsScript.classify(listOf("W: Failed to fetch http://archive.ubuntu.com/ubuntu/dists/resolute/InRelease  Temporary failure resolving 'archive.ubuntu.com'")))
        assertEquals(ToolsFailure.NETWORK, ToolsScript.classify(listOf("E: Unable to locate package python3-venv")))
        assertEquals(ToolsFailure.NETWORK, ToolsScript.classify(listOf("WARNING: fetching https://dl-cdn.alpinelinux.org/alpine/v3.25/main: DNS lookup error")))
        assertEquals(ToolsFailure.NO_SPACE, ToolsScript.classify(listOf("dpkg: error processing archive: No space left on device")))
        assertEquals(ToolsFailure.FAILED, ToolsScript.classify(listOf("E: Sub-process /usr/bin/dpkg returned an error code (1)")))
    }

    @Test
    fun aHalfConfiguredPackageMeansNotDone() {
        val ok = "Package: git\nStatus: install ok installed\n\nPackage: python3\nStatus: install ok installed\n"
        val half = "Package: ca-certificates\nStatus: install ok half-configured\nDescription: 根证书 🔐\n"
        assertTrue(!ToolsScript.dpkgUnfinished(ok))
        assertTrue(ToolsScript.dpkgUnfinished(ok + "\n" + half))
        assertTrue(ToolsScript.dpkgUnfinished("Status: install ok unpacked"))
    }
}
