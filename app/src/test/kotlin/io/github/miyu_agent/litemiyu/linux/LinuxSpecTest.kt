package io.github.miyu_agent.litemiyu.linux

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** 交给核心的规格和 run.sh（docs/03 第八节）。 */
class LinuxSpecTest {
    @get:Rule
    val tmp = TemporaryFolder()

    // nativeLibraryDir 的路径里真的有「=」和「~」；再塞一个单引号试转义
    private val lib = "/data/app/~~Ab12==/io.github.miyu_agent.litemiyu-Cd34==/lib/arm64"
    private val entry = LinuxSpec.Entry(
        id = "ubuntu",
        name = "Ubuntu 26.04.1",
        argv = listOf("$lib/libproot.so", "--kill-on-exit", "-r", "/data/user/0/io.github.miyu_agent.litemiyu/files/linux/ubuntu", "-b", "/storage/emulated/0/它's 文件夹"),
        outside = linkedMapOf("PROOT_LOADER" to "$lib/libproot-loader.so", "PROOT_TMP_DIR" to "/data/user/0/x/cache"),
        inside = linkedMapOf("PATH" to ProotCommand.PATH, "HOME" to "/root", "LANG" to "C.UTF-8"),
        shell = "/bin/bash",
    )

    @Test
    fun specLinesAreTabSeparated() {
        val lines = LinuxSpec.spec(on = true, entry = entry).lines()
        assertEquals("on", lines[0])
        assertEquals("id\tubuntu", lines[1])
        assertEquals("name\tUbuntu 26.04.1", lines[2])
        assertEquals(listOf("argv") + entry.argv, lines[3].split('\t'))
        assertEquals("env\tPROOT_LOADER\t$lib/libproot-loader.so", lines[4])
        assertTrue("env\tPATH\t${ProotCommand.PATH}" in lines)
        assertTrue("shell\t/bin/bash" in lines)
        // 开关关着：第一行 off，其余照写（核心不用也无妨）；没有正在用的：只有一行 off
        assertEquals("off", LinuxSpec.spec(on = false, entry = entry).lines()[0])
        assertEquals("off\n", LinuxSpec.spec(on = true, entry = null))
    }

    @Test
    fun installLineFollowsThePackageManagerAndCoreOwnedVariablesAreLeftOut() {
        val e = LinuxSpec.Entry(
            "alpine", "Alpine 3.25", listOf("/x/libproot.so"), emptyMap(),
            linkedMapOf("PATH" to ProotCommand.PATH, "TERM" to "dumb", "NO_COLOR" to "1", "LANG" to "C.UTF-8"), "/bin/sh",
            install = LinuxSpec.installCommand("apk"),
        )
        val lines = LinuxSpec.spec(on = true, entry = e).lines()
        assertTrue("install\tapk add" in lines)
        // 核心自己给 TERM 等五个、盖过同名的：规格里不写
        assertFalse(lines.any { it.startsWith("env\tTERM\t") || it.startsWith("env\tNO_COLOR\t") })
        assertTrue("env\tLANG\tC.UTF-8" in lines)
        assertEquals("apt-get install -y", LinuxSpec.installCommand("apt"))
        assertEquals(null, LinuxSpec.installCommand("pacman"))
        // 没定的包管理器不写 install 这一行
        assertFalse(LinuxSpec.spec(true, entry).lines().any { it.startsWith("install") })
    }

    @Test
    fun aTabInsideACellIsRefused() {
        val bad = LinuxSpec.Entry("x", "X\tY", emptyList(), emptyMap(), emptyMap(), "/bin/sh")
        assertThrows(IllegalArgumentException::class.java) { LinuxSpec.spec(true, bad) }
    }

    @Test
    fun runScriptQuotesEverythingAndAvoidsEnvForTheProgram() {
        val script = LinuxSpec.runScript(entry)
        val last = script.lines().first { it.contains(" exec ") }
        // 程序的路径带「=」：放在 shell 的「变量=值」后面由 exec 起，不交给 env
        assertTrue(last.startsWith("PROOT_LOADER='$lib/libproot-loader.so' PROOT_TMP_DIR='/data/user/0/x/cache' exec '$lib/libproot.so' "))
        assertTrue(last.contains("'/storage/emulated/0/它'\\''s 文件夹'"))
        assertTrue(last.endsWith("-w \"\$PWD\" /usr/bin/env -i 'PATH=${ProotCommand.PATH}' 'HOME=/root' 'LANG=C.UTF-8' \"\$@\""))
        assertTrue(script.contains("[ \$# -gt 0 ] || set -- /bin/sh"))
    }

    @Test
    fun writeKeepsRunShOnlyWhileSomethingIsInUse() {
        val layout = LinuxLayout(File(tmp.root, "linux"))
        LinuxSpec.write(layout, on = true, entry = entry)
        assertTrue(File(layout.dir, LinuxSpec.RUN).isFile)
        assertEquals("on", File(layout.dir, LinuxSpec.SPEC).readLines()[0])
        LinuxSpec.write(layout, on = true, entry = null)
        assertFalse(File(layout.dir, LinuxSpec.RUN).exists())
        assertEquals("off\n", File(layout.dir, LinuxSpec.SPEC).readText())
        // 写的东西不会被当成发行版的半截或者删到一半的
        assertTrue(layout.parts("ubuntu").isEmpty() && layout.trashes().isEmpty())
        assertEquals(
            mapOf("LITEMIYU_LINUX_SPEC" to File(layout.dir, "spec").path, "LITEMIYU_LINUX_RUN" to File(layout.dir, "run.sh").path),
            LinuxSpec.environment(layout.dir),
        )
    }
}
