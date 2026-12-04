package io.github.miyu_agent.litemiyu.linux

import java.io.File

/** 起一个 PRoot 里的命令要的东西：[argv]（第一个是 libproot.so）和 PRoot 自己的环境变量 [environment]（只有这几个，别的一概不给）。 */
class ProotLaunch(val argv: List<String>, val environment: Map<String, String>) {
    /** 照这个配好的 [ProcessBuilder]：先清空继承来的环境变量（Android 的不漏给 PRoot），再放 [environment]。 */
    fun processBuilder(): ProcessBuilder {
        val builder = ProcessBuilder(argv)
        val env = builder.environment()
        env.clear()
        env.putAll(environment)
        return builder
    }
}

/**
 * 拼 PRoot 的命令行（给核心起命令、debug 入口用）。路径一律交真实路径（[io.github.miyu_agent.litemiyu.CorePaths.real]）。
 *
 * 形状：`libproot.so --kill-on-exit --link2symlink -L -0 -r <根> -w <工作目录> -b /dev -b /proc -b /sys -b /storage
 * -b <files> -b <缓存> <这一家的参数> /usr/bin/env -i PATH=… HOME=/root LANG=C.UTF-8 TMPDIR=/tmp TERM=… <这一家的变量> <命令…>`。
 *
 * - libproot.so 直接当 argv[0] 交给 [ProcessBuilder]，不经 `env A=B` 起：nativeLibraryDir 的路径里有 `=`（`/data/app/~~xxx==/…`），
 *   写在 `env A=B` 后面会被当成变量赋值。
 * - PRoot 外面只给 `PROOT_LOADER`、`PROOT_TMP_DIR`；里面的程序的环境变量经 `/usr/bin/env -i` 交进去，Android 的环境变量
 *   （`ANDROID_ROOT`、`BOOTCLASSPATH` 之类）一个都不带进根文件系统。
 * - 应用的 files、缓存目录照同样的路径绑进去，核心交给命令的路径在 PRoot 里照样能用。
 */
class ProotCommand(nativeLibraryDir: File, private val files: File, private val cache: File) {
    val proot = File(nativeLibraryDir, "libproot.so")
    val loader = File(nativeLibraryDir, "libproot-loader.so")

    /**
     * 在 [rootfs] 里、工作目录 [workDir]（根文件系统里的路径）下跑 [command]。
     * [command] 的第一个（程序）不能带 `=`：`env` 会把它当成变量赋值。
     */
    fun build(rootfs: File, distro: Distro, command: List<String>, workDir: String = "/root", term: String = "xterm-256color"): ProotLaunch {
        require(command.isNotEmpty()) { "command is empty" }
        require('=' !in command.first()) { "the program name must not contain '=': ${command.first()}" }
        require(workDir.startsWith("/")) { "work directory must be absolute inside the root file system" }
        val argv = ArrayList<String>()
        argv += proot.path
        // --sysvipc：不加时 shmget 是 ENOSYS；/dev/shm 绑到根文件系统的 /tmp：不绑的话 Python 的 multiprocessing.Pool 直接报错
        // （两条都是 API 37 模拟器上的实测，h58/distros）。
        argv += listOf("--kill-on-exit", "--link2symlink", "--sysvipc", "-L", "-0", "-r", rootfs.path, "-w", workDir)
        for (bind in listOf("/dev", "/proc", "/sys", "/storage", files.path, cache.path)) argv += listOf("-b", bind)
        argv += listOf("-b", File(rootfs, "tmp").path + ":/dev/shm")
        argv += distro.prootArgs
        argv += listOf("/usr/bin/env", "-i")
        for ((key, value) in inside(distro, term)) argv += "$key=$value"
        argv += command
        val environment = linkedMapOf(
            "PROOT_LOADER" to loader.path,
            "PROOT_TMP_DIR" to cache.path,
        )
        return ProotLaunch(argv, environment)
    }

    /**
     * 给核心的规格（[LinuxSpec]）：PRoot 和它的参数，不带 `-w`、不带后面的命令（核心自己接 `-w <工作目录> <shell> -c …`）。
     * 参数和 [build] 一样，只是 `-w` 拿掉了：PRoot 的选项不分先后。
     */
    fun prefix(rootfs: File, distro: Distro): List<String> {
        val argv = ArrayList<String>()
        argv += proot.path
        argv += listOf("--kill-on-exit", "--link2symlink", "--sysvipc", "-L", "-0", "-r", rootfs.path)
        for (bind in listOf("/dev", "/proc", "/sys", "/storage", files.path, cache.path)) argv += listOf("-b", bind)
        argv += listOf("-b", File(rootfs, "tmp").path + ":/dev/shm")
        argv += distro.prootArgs
        return argv
    }

    /** PRoot 自己要的环境变量（loader、临时目录）。 */
    fun outside(): Map<String, String> = linkedMapOf("PROOT_LOADER" to loader.path, "PROOT_TMP_DIR" to cache.path)

    /** 根文件系统里的环境变量：默认的几个，表里这一家写的盖在上面。 */
    fun inside(distro: Distro, term: String): Map<String, String> {
        val env = linkedMapOf(
            "PATH" to PATH,
            "HOME" to "/root",
            "LANG" to "C.UTF-8",
            "TMPDIR" to "/tmp",
            "TERM" to term,
        )
        env.putAll(distro.env)
        return env
    }

    companion object {
        const val PATH = "/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin"
    }
}
