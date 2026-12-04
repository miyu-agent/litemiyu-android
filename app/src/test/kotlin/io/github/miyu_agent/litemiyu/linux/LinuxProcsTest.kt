package io.github.miyu_agent.litemiyu.linux

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** 找某个根文件系统里在跑的命令：PRoot 进程、它下面的整棵树、给人看的一行。用一个假的 /proc。 */
class LinuxProcsTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val lib = "/data/app/~~Ab==/io.github.miyu_agent.litemiyu-Cd==/lib/x86_64"
    private val root = "/data/user/0/io.github.miyu_agent.litemiyu/files/linux/ubuntu"

    private fun proc(pid: Int, ppid: Int, name: String, vararg argv: String) {
        val d = File(tmp.root, pid.toString()).apply { mkdirs() }
        d.resolve("cmdline").writeBytes(argv.joinToString("\u0000", postfix = "\u0000").toByteArray())
        d.resolve("stat").writeText("$pid ($name) S $ppid $pid $pid 0 -1 4194560 0 0 0 0")
    }

    @Test
    fun findsTheProotForThisRootAndItsWholeTree() {
        proc(100, 1, "litemiyu")
        proc(200, 100, "libproot.so", "$lib/libproot.so", "--kill-on-exit", "-L", "-0", "-r", root, "-w", "/root", "-b", "/dev",
            "/usr/bin/env", "-i", "PATH=/usr/bin", "HOME=/root", "/bin/sh", "-c", "apt-get update && apt-get install -y python3 git")
        proc(201, 200, "sh (2) x", "/bin/sh", "-c", "apt-get update")
        proc(202, 201, "apt-get", "apt-get", "update")
        // 别的发行版的、不是 PRoot 的、自己的父进程号指着自己的：都不算
        proc(300, 100, "libproot.so", "$lib/libproot.so", "-r", "/data/user/0/io.github.miyu_agent.litemiyu/files/linux/alpine", "/bin/sh")
        proc(400, 100, "sh", "/system/bin/sh", "-c", "sleep 1000 # -r $root")
        File(tmp.root, "self").mkdirs()
        val found = LinuxProcs(tmp.root).running(File(root))
        assertEquals(1, found.size)
        val r = found.single()
        assertEquals(200, r.pid)
        assertEquals("apt-get update && apt-get install -y python3 git", r.label)
        // 先子后父
        assertEquals(listOf(202, 201, 200), r.tree)
    }

    @Test
    fun theCoreStyleLaunchShowsTheShell() {
        // 核心照规格起的：-w <目录> <shell> --noprofile --norc -c <看门脚本>，命令原文在环境变量里
        val argv = listOf("$lib/libproot.so", "--kill-on-exit", "-r", root, "-b", "/storage", "-w", "/storage/emulated/0/LiteMiyu/项目 🐧",
            "/bin/bash", "--noprofile", "--norc", "-c", "eval \"\$LITEMIYU_COMMAND\"")
        assertTrue(LinuxProcs.isProotFor(argv, root))
        assertFalse(LinuxProcs.isProotFor(argv, "$root-old"))
        assertEquals("eval \"\$LITEMIYU_COMMAND\"", LinuxProcs.label(argv))
        assertTrue(LinuxProcs.isProotFor(listOf("$lib/libproot.so", "--rootfs=$root", "/bin/true"), root))
    }

    @Test
    fun ppidSurvivesParenthesesInTheName() {
        assertEquals(42, LinuxProcs.parsePpid("7 (a) b (c)) S 42 7 7 0"))
        assertEquals(null, LinuxProcs.parsePpid("garbage"))
    }
}
