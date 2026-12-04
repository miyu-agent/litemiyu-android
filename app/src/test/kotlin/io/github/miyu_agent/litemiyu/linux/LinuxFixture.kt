package io.github.miyu_agent.litemiyu.linux

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.file.Files

/** 安装器、管理的测试共用的：临时目录、本机服务器、一张只有一项（`demo`，x86_64 有包、arm64 还没填好）的表。 */
class LinuxFixture : AutoCloseable {
    val base: File = Files.createTempDirectory("lma-linux").toFile().canonicalFile
    val layout = LinuxLayout(File(base, "linux"))
    val server = TestServer()
    val fs = NioFs()

    /** 包的内容：tar.gz。 */
    fun publish(tar: ByteArray, path: String = PATH): ByteArray {
        val gz = TarWriter.gzip(tar)
        server.files[path] = gz
        return gz
    }

    fun table(
        archive: ByteArray,
        format: String = "tar.gz",
        unpacked: Long = 1_000_000,
        sha: String = DownloaderTest.sha256(archive),
        files: JSONArray = JSONArray(),
        id: String = "demo",
    ): DistroTable = DistroTable.parse(tableJson(id, sha, archive.size.toLong(), format, unpacked, files).toString())

    fun installer(table: DistroTable, abis: List<String> = listOf("x86_64"), free: Long = Long.MAX_VALUE, now: Long = 1_764_806_400_000L) =
        LinuxInstaller(layout, table, fs, abis, Downloader(allowHttp = true), freeSpace = { free }, now = { now })

    override fun close() {
        server.close()
        fs.deleteTree(base)
    }

    companion object {
        const val PATH = "/demo/rootfs-x86_64.tar.gz"

        fun tableJson(id: String, sha: String, size: Long, format: String, unpacked: Long, files: JSONArray): JSONObject {
            val distro = JSONObject()
                .put("id", id)
                .put("name", JSONObject().put("en", "Demo Linux").put("zh", "演示 Linux 🐧"))
                .put("summary", JSONObject().put("en", "For tests.").put("zh", "测试用的，带表情 ✅"))
                .put("recommended", false)
                .put("packageManager", "apk")
                .put("version", "1.2.3")
                .put("mirror", "https://mirror.invalid/base")
                .put("format", format)
                .put("unpackedBytes", unpacked)
                .put(
                    "abis",
                    JSONObject()
                        .put("x86_64", JSONObject().put("path", PATH).put("sha256", sha).put("size", size))
                        .put("arm64-v8a", JSONObject().put("path", JSONObject.NULL).put("sha256", JSONObject.NULL).put("size", JSONObject.NULL)),
                )
                .put("files", files)
                .put("env", JSONObject().put("DEMO", "演示"))
                .put("prootArgs", JSONArray().put("--sysvipc"))
            return JSONObject().put("schema", 1).put("distros", JSONArray().put(distro))
        }
    }
}
