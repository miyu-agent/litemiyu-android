package io.github.miyu_agent.litemiyu.linux

import android.content.Context
import android.net.ConnectivityManager
import android.os.Build
import io.github.miyu_agent.litemiyu.BuildConfig
import io.github.miyu_agent.litemiyu.CorePaths
import java.io.File

/**
 * 设备上「Linux 环境」的一套东西：发行版表（`assets/linux/distros.json`）、目录（`<files 的真实路径>/linux`）、
 * 安装器、管理、拼 PRoot 命令行的。界面和 debug 入口从这里拿。
 */
class AndroidLinux(context: Context) {
    private val app = context.applicationContext
    private val paths = CorePaths(File(app.applicationInfo.nativeLibraryDir), app.filesDir, app.cacheDir)

    val table: DistroTable = DistroTable.parse(app.assets.open(TABLE).use { it.readBytes().toString(Charsets.UTF_8) })
    val layout = LinuxLayout(File(paths.files, "linux"))
    val abis: List<String> = Build.SUPPORTED_ABIS.toList()
    /**
     * 可用空间。debug 包里 `files/debug-linux-free` 写了一个数时用它（实测「空间不够」用的假上限：`run-as` 写进去，测完删掉）。
     */
    val freeSpace: (File) -> Long = { dir ->
        val fake = if (BuildConfig.DEBUG) File(paths.files, DEBUG_FREE).takeIf { it.isFile }?.readText()?.trim()?.toLongOrNull() else null
        fake ?: dir.usableSpace
    }
    private fun debugFlag(name: String): Boolean = BuildConfig.DEBUG && File(paths.files, name).isFile

    val installer = LinuxInstaller(layout, table, AndroidFs, abis, Downloader(wrongSha = { debugFlag(DEBUG_BAD_SHA) }), freeSpace = freeSpace)

    /** debug 包实测「PRoot 不在」用：`files/debug-linux-bad-proot` 在时，给核心的规格里 PRoot 的路径写成一个不存在的（开关动一下就重写）。 */
    val badProot: Boolean get() = debugFlag(DEBUG_BAD_PROOT)
    val store = LinuxStore(layout, table, AndroidFs)
    val command = ProotCommand(File(app.applicationInfo.nativeLibraryDir), paths.files, paths.cacheDir)

    /**
     * 系统现在用的 DNS 服务器（写进 `/etc/resolv.conf`）。读系统的网络状态要 `ACCESS_NETWORK_STATE` 权限，没有或者读不到时
     * 交回空列表，安装器用兜底的。
     */
    fun dnsServers(): List<String> = try {
        val manager = app.getSystemService(ConnectivityManager::class.java)
        val network = manager?.activeNetwork
        val properties = network?.let { manager.getLinkProperties(it) }
        properties?.dnsServers?.mapNotNull { it.hostAddress } ?: emptyList()
    } catch (_: SecurityException) {
        emptyList()
    }

    companion object {
        const val TABLE = "linux/distros.json"
        const val DEBUG_FREE = "debug-linux-free"
        const val DEBUG_BAD_SHA = "debug-linux-bad-sha"
        const val DEBUG_BAD_PROOT = "debug-linux-bad-proot"
    }
}
