package io.github.miyu_agent.litemiyu.linux

import org.json.JSONObject
import java.io.File
import java.io.IOException

/**
 * 「Linux 环境」在应用私有目录里的布局，[dir] 一般是 `<files 的真实路径>/linux`：
 *
 * - `<编号>/`：装好的根文件系统。
 * - `<编号>.staging/`：正在解的；解到一半断了的，下次装时整个删掉重解。
 * - `<编号>.installed`：装好了的标记（JSON：版本、包的 SHA-256、装好的时刻）。有目录、没标记的不算装好。
 * - `<编号>.<SHA-256 的前 16 位>.part`：正在下的包；名字里带校验值，表里换了版本时旧的半截不会被接着下。
 *   （编号里没有 `.`，所以 `alpine.` 开头的不会是 `alpine-edge` 的。）
 * - `<编号>.trash-<时刻>/`：正在删的（先改名再删，删到一半断了的下次列出时接着删）。
 * - `active`：正在用的是哪一个（一行编号）。
 */
class LinuxLayout(val dir: File) {
    fun root(id: String) = File(dir, id)
    fun staging(id: String) = File(dir, "$id.staging")
    fun marker(id: String) = File(dir, "$id.installed")
    fun part(id: String, sha256: String) = File(dir, "$id.${sha256.take(16)}.part")
    fun trash(id: String, now: Long) = File(dir, "$id.trash-$now")
    val active = File(dir, "active")

    /** 这一家所有的下载半截（包括表里换版本以前留下的）。 */
    fun parts(id: String): List<File> =
        (dir.listFiles() ?: emptyArray()).filter { PART.matches(it.name) && it.name.startsWith("$id.") && it.isFile }

    /** 删到一半的。 */
    fun trashes(): List<File> = (dir.listFiles() ?: emptyArray()).filter { it.name.contains(".trash-") }

    fun readMarker(id: String): Installed? {
        val file = marker(id)
        if (!file.isFile) return null
        return try {
            val o = JSONObject(file.readText(Charsets.UTF_8))
            val version = o.opt("version") as? String ?: return null
            val sha = o.opt("sha256") as? String ?: return null
            val at = (o.opt("installedAt") as? Number)?.toLong() ?: return null
            Installed(version, sha, at)
        } catch (_: Exception) {
            null
        }
    }

    @Throws(IOException::class)
    fun writeMarker(id: String, installed: Installed) {
        val o = JSONObject()
        o.put("version", installed.version)
        o.put("sha256", installed.sha256)
        o.put("installedAt", installed.installedAt)
        writeSmall(marker(id), o.toString() + "\n")
    }

    companion object {
        private val PART = Regex("[a-z0-9-]+\\.[0-9a-f]{16}\\.part")
    }

    /** 写一个小文件：先写旁边的临时文件再改名，断电时不会留下半个。 */
    @Throws(IOException::class)
    fun writeSmall(file: File, text: String) {
        val temporary = File(file.path + ".tmp")
        temporary.writeText(text, Charsets.UTF_8)
        if (!temporary.renameTo(file)) {
            temporary.delete()
            throw IOException("cannot write ${file.path}")
        }
    }
}
