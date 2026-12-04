package io.github.miyu_agent.litemiyu.linux

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 拼 PRoot 的命令行：参数的形状、Android 的环境变量不漏进去、路径里带 `=` 照样对。 */
class ProotCommandTest {
    private val f = LinuxFixture()
    private val distro = f.table("x".toByteArray()).distros.single()
    private val native = File("/data/app/~~AbC==/io.github.miyu_agent.litemiyu-XyZ==/lib/x86_64")
    private val files = File("/data/data/io.github.miyu_agent.litemiyu/files")
    private val cache = File("/data/data/io.github.miyu_agent.litemiyu/cache")
    private val command = ProotCommand(native, files, cache)
    private val rootfs = File(files, "linux/demo")

    @After
    fun tearDown() = f.close()

    @Test
    fun argvHasTheAgreedShape() {
        val launch = command.build(rootfs, distro, listOf("/bin/sh", "-c", "echo 你好 🐧 && A=B env"), workDir = "/root/项目")
        val expected = listOf(
            "$native/libproot.so", "--kill-on-exit", "--link2symlink", "--sysvipc", "-L", "-0", "-r", rootfs.path, "-w", "/root/项目",
            "-b", "/dev", "-b", "/proc", "-b", "/sys", "-b", "/storage", "-b", files.path, "-b", cache.path,
            "-b", "${rootfs.path}/tmp:/dev/shm",
            "--sysvipc",
            "/usr/bin/env", "-i",
            "PATH=${ProotCommand.PATH}", "HOME=/root", "LANG=C.UTF-8", "TMPDIR=/tmp", "TERM=xterm-256color", "DEMO=演示",
            "/bin/sh", "-c", "echo 你好 🐧 && A=B env",
        )
        assertEquals(expected, launch.argv)
        // nativeLibraryDir 里的「=」只在 argv[0] 和 PROOT_LOADER 里，从不在 env 的赋值后面
        val envAt = launch.argv.indexOf("/usr/bin/env")
        assertTrue(launch.argv.drop(envAt).none { it.contains(native.path) })
        assertEquals("$native/libproot.so", launch.argv[0])
    }

    @Test
    fun outsideEnvironmentIsOnlyProotsOwn() {
        val launch = command.build(rootfs, distro, listOf("/bin/true"))
        assertEquals(mapOf("PROOT_LOADER" to "$native/libproot-loader.so", "PROOT_TMP_DIR" to cache.path), launch.environment)
        val builder = launch.processBuilder()
        // 测试的 JVM 自己有 PATH、HOME 等环境变量：processBuilder 必须全清掉
        assertTrue(System.getenv().isNotEmpty())
        assertEquals(launch.environment, builder.environment().toMap())
        assertEquals(launch.argv, builder.command())
    }

    @Test
    fun insideEnvironmentHasNoAndroidVariables() {
        val launch = command.build(rootfs, distro, listOf("/bin/true"), term = "dumb")
        val envAt = launch.argv.indexOf("-i")
        val assignments = launch.argv.drop(envAt + 1).takeWhile { it.contains('=') && !it.startsWith("/") }
        val names = assignments.map { it.substringBefore('=') }
        assertEquals(listOf("PATH", "HOME", "LANG", "TMPDIR", "TERM", "DEMO"), names)
        assertTrue(assignments.contains("TERM=dumb"))
        assertTrue(names.none { it.startsWith("ANDROID") || it == "BOOTCLASSPATH" || it == "LD_PRELOAD" })
    }

    @Test
    fun tableEnvOverridesDefaults() {
        val custom = DistroTable.parse(
            LinuxFixture.tableJson("demo", "a".repeat(64), 1, "tar.gz", 1, org.json.JSONArray()).also {
                it.getJSONArray("distros").getJSONObject(0).put("env", org.json.JSONObject().put("PATH", "/opt/bin:/usr/bin"))
            }.toString(),
        ).distros.single()
        assertEquals("/opt/bin:/usr/bin", command.inside(custom, "dumb")["PATH"])
    }

    @Test
    fun badCommandsAreRefused() {
        assertThrows(IllegalArgumentException::class.java) { command.build(rootfs, distro, emptyList()) }
        assertThrows(IllegalArgumentException::class.java) { command.build(rootfs, distro, listOf("A=B")) }
        assertThrows(IllegalArgumentException::class.java) { command.build(rootfs, distro, listOf("/bin/sh"), workDir = "root") }
    }

    @Test
    fun prefixForTheCoreIsBuildWithoutWorkDirAndCommand() {
        val prefix = command.prefix(rootfs, distro)
        val full = command.build(rootfs, distro, listOf("/bin/true"), workDir = "/root").argv
        // 规格里的 argv：同样的参数，只是不带 -w 和后面的命令（核心自己接）
        assertEquals(full.takeWhile { it != "/usr/bin/env" }.filterIndexed { k, _ -> k != full.indexOf("-w") && k != full.indexOf("-w") + 1 }, prefix)
        assertTrue("-w" !in prefix && "/usr/bin/env" !in prefix)
        assertEquals(mapOf("PROOT_LOADER" to "$native/libproot-loader.so", "PROOT_TMP_DIR" to cache.path), command.outside())
    }
}
