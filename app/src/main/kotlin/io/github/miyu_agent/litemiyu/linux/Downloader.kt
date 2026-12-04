package io.github.miyu_agent.litemiyu.linux

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * 下载根文件系统的包到 `.part` 文件，核对大小和 SHA-256。
 *
 * - 只许 https（[allowHttp] 只给单元测试用本机的 http 服务器）；重定向只跟到 https（`HttpURLConnection` 本来就不跟 https → http）。
 * - `.part` 已经有一部分时用 HTTP Range 接着下；服务器回 200（不认 Range）就从头来；回 416 或者给的范围对不上也从头来。
 * - 下完核对：大小、SHA-256 不对就删掉。这一次是接着上次下的，就从头再下一遍再核对（上次留下的可能是别的版本的半截）；
 *   从头下的还不对，报 [FailureKind.CHECKSUM]。
 * - 取消（[Cancel]）时断开连接，`.part` 留着，下次接着下。
 */
class Downloader(
    private val allowHttp: Boolean = false,
    private val connectTimeoutMillis: Int = 15_000,
    private val readTimeoutMillis: Int = 30_000,
    /** debug 包实测「校验不对」用：为真时照一个不可能对上的校验值核对（[AndroidLinux] 看 `files/debug-linux-bad-sha`）。 */
    private val wrongSha: () -> Boolean = { false },
) {
    @Throws(InstallFailure::class)
    fun download(url: String, part: File, size: Long, sha256: String, cancel: Cancel, progress: (done: Long, total: Long) -> Unit) {
        checkScheme(url)
        val expected = if (wrongSha()) "0".repeat(64) else sha256
        val resumed = part.isFile && part.length() > 0
        fetch(url, part, size, cancel, progress)
        val problem = verify(part, size, expected) ?: return
        part.delete()
        if (!resumed) throw InstallFailure(FailureKind.CHECKSUM, problem)
        fetch(url, part, size, cancel, progress)
        val again = verify(part, size, expected) ?: return
        part.delete()
        throw InstallFailure(FailureKind.CHECKSUM, again)
    }

    private fun checkScheme(url: String) {
        val ok = url.startsWith("https://") || (allowHttp && url.startsWith("http://"))
        if (!ok) throw InstallFailure(FailureKind.NETWORK, "only https downloads are allowed: $url")
    }

    /** 把 [part] 下到 [size] 字节。[restarted] 表示已经从头来过一次了，不再来第二次。 */
    private fun fetch(url: String, part: File, size: Long, cancel: Cancel, progress: (Long, Long) -> Unit, restarted: Boolean = false) {
        var have = if (part.isFile) part.length() else 0L
        if (have > size) {
            part.delete()
            have = 0
        }
        progress(have, size)
        if (have == size) return
        if (cancel.requested) throw InstallFailure(FailureKind.CANCELLED, "cancelled")
        val connection = try {
            URL(url).openConnection() as HttpURLConnection
        } catch (e: IOException) {
            throw InstallFailure(FailureKind.NETWORK, "cannot open $url: ${e.message}", e)
        }
        cancel.attach(connection)
        try {
            connection.connectTimeout = connectTimeoutMillis
            connection.readTimeout = readTimeoutMillis
            connection.instanceFollowRedirects = true
            connection.setRequestProperty("Accept-Encoding", "identity")
            if (have > 0) connection.setRequestProperty("Range", "bytes=$have-")
            val code = connection.responseCode
            checkScheme(connection.url.toString())
            val append = when {
                have > 0 && code == HttpURLConnection.HTTP_PARTIAL ->
                    connection.getHeaderField("Content-Range")?.startsWith("bytes $have-") == true
                code == HttpURLConnection.HTTP_OK -> false
                have > 0 && code == 416 -> false
                else -> throw InstallFailure(FailureKind.NETWORK, "HTTP $code from ${connection.url}")
            }
            if (!append && have > 0) {
                // 服务器不认 Range（回 200）：照样能用，从头写；回 416、或者给的范围对不上：断开、从头再要一遍。
                part.delete()
                if (code != HttpURLConnection.HTTP_OK) {
                    if (restarted) throw InstallFailure(FailureKind.NETWORK, "server keeps refusing the range request")
                    connection.disconnect()
                    cancel.attach(null)
                    return fetch(url, part, size, cancel, progress, restarted = true)
                }
                have = 0
            }
            copyBody(connection, part, append, have, size, cancel, progress)
        } catch (e: InstallFailure) {
            throw e
        } catch (e: IOException) {
            if (cancel.requested) throw InstallFailure(FailureKind.CANCELLED, "cancelled", e)
            throw InstallFailure(FailureKind.NETWORK, "download of $url failed: ${e.message}", e)
        } finally {
            cancel.attach(null)
            connection.disconnect()
        }
    }

    private fun copyBody(
        connection: HttpURLConnection,
        part: File,
        append: Boolean,
        start: Long,
        size: Long,
        cancel: Cancel,
        progress: (Long, Long) -> Unit,
    ) {
        var have = start
        val output = try {
            FileOutputStream(part, append)
        } catch (e: IOException) {
            throw localFailure(part, e)
        }
        output.use { sink ->
            connection.inputStream.use { body ->
                val buffer = ByteArray(CHUNK)
                while (true) {
                    if (cancel.requested) throw InstallFailure(FailureKind.CANCELLED, "cancelled")
                    val n = body.read(buffer)
                    if (n < 0) break
                    if (have + n > size) {
                        sink.close()
                        part.delete()
                        throw InstallFailure(FailureKind.CHECKSUM, "server sent more than the expected $size bytes")
                    }
                    try {
                        sink.write(buffer, 0, n)
                    } catch (e: IOException) {
                        throw localFailure(part, e)
                    }
                    have += n
                    progress(have, size)
                }
            }
        }
        if (cancel.requested) throw InstallFailure(FailureKind.CANCELLED, "cancelled")
        if (have < size) throw InstallFailure(FailureKind.NETWORK, "connection closed after $have of $size bytes")
    }

    companion object {
        private const val CHUNK = 64 * 1024

        /** 大小、SHA-256 都对时交回 null，否则交回哪里不对。 */
        fun verify(file: File, size: Long, sha256: String): String? {
            val length = file.length()
            if (length != size) return "size is $length bytes, expected $size"
            val actual = sha256Of(file)
            return if (actual == sha256) null else "sha256 is $actual, expected $sha256"
        }

        fun sha256Of(file: File): String {
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buffer = ByteArray(CHUNK)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    digest.update(buffer, 0, n)
                }
            }
            return digest.digest().joinToString("") { "%02x".format(it) }
        }

        /** 写本机文件出的错：空间不够的认出来，别的算写文件出错。 */
        fun localFailure(file: File, e: IOException): InstallFailure =
            if (isNoSpace(e)) {
                InstallFailure(FailureKind.NO_SPACE, "no space left writing ${file.name}", e)
            } else {
                InstallFailure(FailureKind.UNPACK, "cannot write ${file.name}: ${e.message}", e)
            }

        /** 认「空间不够」：设备上的 ErrnoException 消息里有 ENOSPC，JVM 上是 "No space left on device"。 */
        fun isNoSpace(e: Throwable): Boolean {
            var t: Throwable? = e
            while (t != null) {
                val m = t.message ?: ""
                if ("ENOSPC" in m || "No space left" in m || "EDQUOT" in m) return true
                t = t.cause
            }
            return false
        }
    }
}
