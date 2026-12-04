package io.github.miyu_agent.litemiyu.linux

import java.io.IOException

/**
 * 装好以后写进根文件系统的文件：`/etc/resolv.conf`（Android 没有这个文件，PRoot 里的程序要靠它找 DNS）、`/etc/hosts`，
 * 再加表里这一家写的 [Distro.files]。都经 [RootedTree] 写：例如 Ubuntu 的 resolv.conf 原来是指到 systemd 的符号链接，
 * 这里换成普通文件，不会经链接写到别处。
 */
object InitFiles {
    /** 调用的一方没给 DNS 服务器（读不到系统的）时用的。 */
    val FALLBACK_DNS = listOf("8.8.8.8", "1.1.1.1")

    private val ADDRESS = Regex("[0-9A-Fa-f:.]+(%[A-Za-z0-9_.-]+)?")

    fun resolvConf(dns: List<String>): String {
        // 只收像 IP 地址的（IPv4、IPv6，带不带网卡后缀），防止怪字符串写进文件；一个都没有就用兜底的。
        val servers = dns.map { it.trim() }.filter { it.isNotEmpty() && ADDRESS.matches(it) }.distinct().take(3)
        return (servers.ifEmpty { FALLBACK_DNS }).joinToString("") { "nameserver $it\n" }
    }

    const val HOSTS = "127.0.0.1 localhost\n::1 localhost ip6-localhost ip6-loopback\n"

    @Throws(IOException::class)
    fun write(tree: RootedTree, distro: Distro, dns: List<String>) {
        tree.writeFile(listOf("etc", "resolv.conf"), resolvConf(dns).toByteArray(Charsets.UTF_8), 0x1a4) // 0644
        tree.writeFile(listOf("etc", "hosts"), HOSTS.toByteArray(Charsets.UTF_8), 0x1a4)
        for (file in distro.files) {
            val path = RootedTree.normalize(file.path) ?: throw UnsafePathException("unsafe path in distro table: ${file.path}")
            tree.writeFile(path, file.text.toByteArray(Charsets.UTF_8), file.mode and 0x1ff)
        }
    }
}
