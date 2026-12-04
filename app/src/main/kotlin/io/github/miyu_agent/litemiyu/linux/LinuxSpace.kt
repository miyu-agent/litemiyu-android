package io.github.miyu_agent.litemiyu.linux

/**
 * 装一个发行版要多少空间、给人看的几个数。不碰 Android，JVM 测试守着；界面（引导和设置共用的清单）只从这里取。
 */
object LinuxSpace {
    /** 一个发行版在这台设备上的几个数（字节）。[download] 是要下的包（没有这台设备的包时 null）。 */
    data class Sizes(val download: Long?, val installed: Long, val tools: Long?)

    fun sizes(distro: Distro, abis: List<String>): Sizes {
        val abi = distro.abiFor(abis)
        return Sizes(
            download = abi?.let { distro.downloads.getValue(it).size },
            installed = distro.installedBytes ?: distro.unpackedBytes,
            tools = distro.toolsBytes,
        )
    }

    /**
     * 装 [distro] 还要多少空间：没下完的那一截（[have] 是已经下了的）+ 解开（和 [LinuxInstaller] 查的一样，取「解开大约多大」和实测装好的大的那个）
     * + 勾了 Python、git 时它们多占的 + 余量 [RESERVE]。已经装好、只差 Python 和 git 的（[installed]）只算后两样。
     * 表里的「装好占多大」「Python、git 多占多少」是实际占的块（[diskBytes]），不是文件大小之和。
     */
    fun need(distro: Distro, abis: List<String>, have: Long, withTools: Boolean, installed: Boolean = false): Long {
        val s = sizes(distro, abis)
        val tools = if (withTools) s.tools ?: 0 else 0
        if (installed) return tools + RESERVE
        val download = s.download ?: 0
        return (download - have).coerceAtLeast(0) + maxOf(distro.unpackedBytes, s.installed) + tools + RESERVE
    }

    /**
     * 余量 128 MB：装 Python、git 时包管理器先把要装的包下下来、装完才删（Ubuntu 实测最多比装好以后多占 41 MB，h68 笔记），装好以后的数里没有这一截；
     * 再给手机自己留一点（空间用光时系统和别的应用都会出错）。所以空间检查比清单上「装好约多大」多要这么多。
     */
    const val RESERVE = 128L * 1024 * 1024

    /** 空间够不够：不够时交回还差多少，够了交回 null。 */
    fun shortBy(need: Long, free: Long): Long? = if (free >= need) null else need - free
}
