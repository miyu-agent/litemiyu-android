package io.github.miyu_agent.litemiyu.linux

import io.github.miyu_agent.litemiyu.acp.arr
import io.github.miyu_agent.litemiyu.acp.bool
import io.github.miyu_agent.litemiyu.acp.long
import io.github.miyu_agent.litemiyu.acp.obj
import io.github.miyu_agent.litemiyu.acp.objects
import io.github.miyu_agent.litemiyu.acp.str
import io.github.miyu_agent.litemiyu.acp.strings
import org.json.JSONException
import org.json.JSONObject

/**
 * 给用户看的字，每种语言一份（键照 [io.github.miyu_agent.litemiyu.platform.LanguageTable.words]：`en`、`zh`（简体）……），
 * 英文、简体中文必有。没有这种语言的用英文（不拿别的中文顶）。
 */
class Localized(private val texts: Map<String, String>) {
    constructor(en: String, zh: String) : this(mapOf("en" to en, "zh" to zh))

    /** 英文的那一份（给核心看的名字，不随界面语言变）。 */
    val en: String get() = texts.getValue("en")

    /** 简体中文的那一份。 */
    val zh: String get() = texts.getValue("zh")

    /** [key] 是 [io.github.miyu_agent.litemiyu.platform.LanguageTable.words] 给的键。 */
    fun pick(key: String): String = texts[key] ?: texts.getValue("en")
}

/** 一个 ABI 的根文件系统包：镜像基础地址后面接的路径、SHA-256（小写十六进制）、字节数。 */
class DistroDownload(val path: String, val sha256: String, val size: Long)

/** 装好以后写进根文件系统的一个文件（路径相对根目录，[mode] 是权限位）。 */
class DistroFile(val path: String, val text: String, val mode: Int)

/**
 * 发行版表里的一项。字段的意思见 `assets/linux/distros.json` 开头的说明；代码里不写死任何一家。
 *
 * [downloads] 只有地址、校验值、大小都齐了的 ABI；表里写了、但还没填齐的（还在量的）记在 [pendingAbis]，装的时候报「还没有」。
 */
class Distro(
    val id: String,
    val name: Localized,
    val summary: Localized,
    val recommended: Boolean,
    val packageManager: String,
    val version: String,
    val mirror: String,
    val format: String,
    val unpackedBytes: Long,
    /** 装好以后根文件系统实测占多大（字节，给人看的「装好约多大」）；没量的是 null，用 [unpackedBytes]。 */
    val installedBytes: Long? = null,
    /** 再装上 Python 和 git（[ToolsScript]）实测多占多少；没量的是 null。 */
    val toolsBytes: Long? = null,
    val downloads: Map<String, DistroDownload>,
    val pendingAbis: Set<String>,
    val files: List<DistroFile>,
    val env: Map<String, String>,
    val prootArgs: List<String>,
) {
    /** 这一家在 [abis]（设备支持的，靠前的优先）里第一个有包的 ABI；都没有时 null。 */
    fun abiFor(abis: List<String>): String? = abis.firstOrNull { it in downloads }

    /** 下载地址：[mirror]（null 用表里默认的）去掉结尾的 `/`，接上这个 ABI 的路径。 */
    fun url(abi: String, mirror: String? = null): String =
        (mirror ?: this.mirror).trimEnd('/') + downloads.getValue(abi).path
}

/** 发行版表：照表里的先后。读坏的表抛 [IllegalArgumentException]（表是随应用带的，坏了是我们的错，测试会抓到）。 */
class DistroTable(val distros: List<Distro>) {
    operator fun get(id: String): Distro? = distros.firstOrNull { it.id == id }

    companion object {
        const val SCHEMA = 1
        val ABIS = setOf("arm64-v8a", "armeabi-v7a", "x86_64")
        val PACKAGE_MANAGERS = setOf("apk", "apt", "pacman", "dnf")
        private val ID = Regex("[a-z0-9]+(-[a-z0-9]+)*")
        private val SHA256 = Regex("[0-9a-f]{64}")
        private val ENV_NAME = Regex("[A-Za-z_][A-Za-z0-9_]*")
        private val MODE = Regex("[0-7]{3,4}")

        fun parse(text: String): DistroTable {
            val root = try {
                JSONObject(text)
            } catch (e: JSONException) {
                throw IllegalArgumentException("distro table is not JSON: ${e.message}", e)
            }
            require(root.long("schema") == SCHEMA.toLong()) { "distro table schema must be $SCHEMA" }
            val list = root.arr("distros") ?: throw IllegalArgumentException("distro table has no distros")
            val distros = list.objects().map(::distro)
            require(distros.size == list.length()) { "every distro must be an object" }
            require(distros.map { it.id }.toSet().size == distros.size) { "distro ids must be unique" }
            return DistroTable(distros)
        }

        private fun distro(o: JSONObject): Distro {
            val id = need(o.str("id"), "id")
            require(id.length <= 32 && ID.matches(id)) { "bad distro id: $id" }
            fun field(name: String) = "$id.$name"
            val pm = need(o.str("packageManager"), field("packageManager"))
            require(pm in PACKAGE_MANAGERS) { "${field("packageManager")}: unknown $pm" }
            val mirror = need(o.str("mirror"), field("mirror"))
            require(mirror.startsWith("https://")) { "${field("mirror")} must be https" }
            val unpacked = need(o.long("unpackedBytes"), field("unpackedBytes"))
            require(unpacked > 0) { "${field("unpackedBytes")} must be positive" }
            val abis = need(o.obj("abis"), field("abis"))
            val downloads = LinkedHashMap<String, DistroDownload>()
            val pending = LinkedHashSet<String>()
            for (abi in abis.keys()) {
                require(abi in ABIS) { "${field("abis")}: unknown ABI $abi" }
                val a = abis.obj(abi) ?: throw IllegalArgumentException("${field("abis")}.$abi must be an object")
                val path = a.str("path")
                val sha = a.str("sha256")
                val size = a.long("size")
                if (path == null || sha == null || size == null) {
                    pending += abi
                    continue
                }
                require(path.startsWith("/") && !path.contains("..")) { "${field("abis")}.$abi.path must start with /" }
                require(SHA256.matches(sha)) { "${field("abis")}.$abi.sha256 must be 64 lowercase hex digits" }
                require(size > 0) { "${field("abis")}.$abi.size must be positive" }
                downloads[abi] = DistroDownload(path, sha, size)
            }
            return Distro(
                id = id,
                name = localized(o, "name", id),
                summary = localized(o, "summary", id),
                recommended = o.bool("recommended") ?: false,
                packageManager = pm,
                version = need(o.str("version"), field("version")),
                mirror = mirror,
                format = need(o.str("format"), field("format")),
                unpackedBytes = unpacked,
                installedBytes = o.long("installedBytes")?.also { require(it > 0) { "${field("installedBytes")} must be positive" } },
                toolsBytes = o.long("toolsBytes")?.also { require(it > 0) { "${field("toolsBytes")} must be positive" } },
                downloads = downloads,
                pendingAbis = pending,
                files = (o.arr("files")?.objects() ?: emptyList()).map { file(it, id) },
                env = envOf(o.obj("env"), id),
                prootArgs = o.arr("prootArgs")?.strings() ?: emptyList(),
            )
        }

        private fun localized(o: JSONObject, key: String, id: String): Localized {
            val v = need(o.obj(key), "$id.$key")
            need(v.str("en"), "$id.$key.en")
            need(v.str("zh"), "$id.$key.zh")
            return Localized(v.keys().asSequence().mapNotNull { k -> v.str(k)?.let { k to it } }.toMap())
        }

        private fun file(o: JSONObject, id: String): DistroFile {
            val path = need(o.str("path"), "$id.files.path")
            require(RootedTree.normalize(path)?.isNotEmpty() == true) { "$id.files: unsafe path $path" }
            val mode = o.str("mode") ?: "644"
            require(MODE.matches(mode)) { "$id.files.mode must be octal: $mode" }
            return DistroFile(path, need(o.str("text"), "$id.files.text"), mode.toInt(8))
        }

        private fun envOf(o: JSONObject?, id: String): Map<String, String> {
            if (o == null) return emptyMap()
            val out = LinkedHashMap<String, String>()
            for (key in o.keys()) {
                require(ENV_NAME.matches(key)) { "$id.env: bad name $key" }
                out[key] = need(o.str(key), "$id.env.$key")
            }
            return out
        }

        private fun <T> need(value: T?, what: String): T = value ?: throw IllegalArgumentException("distro table: $what is missing")
    }
}
