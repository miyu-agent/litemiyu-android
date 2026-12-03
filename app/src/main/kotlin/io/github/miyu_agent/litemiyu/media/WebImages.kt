package io.github.miyu_agent.litemiyu.media

import androidx.compose.runtime.mutableStateMapOf
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * 回答里引用的网上的图片（docs/02 第七节第 7 条）：默认不加载，人点了才加载这一张。只认 https（跳转也只跟 https 的，最多 3 次），
 * 连接、读各限时，超过 [MAX_BYTES] 就停；不带 cookie，不带别的请求头。下好的放进应用的缓存（`attach/web/`），以后照本机的图显示。
 *
 * 每个地址的状态记在这个进程里（[states]）：滚出屏幕再回来、换了会话再回来都不用再点一次；进程没了就没了。
 */
class WebImages(private val dir: File) {
    sealed interface State {
        data object Loading : State
        data class Loaded(val path: String) : State

        /** 没成：[reason] 是给人看的原因的种类（界面照它取字）。 */
        data class Failed(val reason: Reason) : State
    }

    enum class Reason { TOO_BIG, NOT_IMAGE, NETWORK, REFUSED }

    /** 地址 → 状态；没点过的不在里面。界面读它（Compose 的状态，变了就重画）。 */
    val states = mutableStateMapOf<String, State>()

    /** 在后台线程上调：下载 [url]，结果写进 [states]。 */
    fun load(url: String) {
        states[url] = State.Loading
        states[url] = try {
            val file = File(dir, sha1(url))
            if (!file.isFile || file.length() == 0L) download(url, file)
            if (ImageCodec.decode(file, 64) == null) {
                file.delete()
                State.Failed(Reason.NOT_IMAGE)
            } else {
                State.Loaded(file.path)
            }
        } catch (_: TooBig) {
            State.Failed(Reason.TOO_BIG)
        } catch (_: Refused) {
            State.Failed(Reason.REFUSED)
        } catch (_: IOException) {
            State.Failed(Reason.NETWORK)
        }
    }

    private class TooBig : IOException("too big")
    private class Refused(why: String) : IOException(why)

    private fun download(start: String, file: File) {
        var url = start
        repeat(MAX_REDIRECTS + 1) {
            val u = URL(url)
            if (u.protocol != "https") throw Refused("not https")
            val conn = u.openConnection() as HttpURLConnection
            try {
                conn.instanceFollowRedirects = false
                conn.connectTimeout = CONNECT_MS
                conn.readTimeout = READ_MS
                conn.useCaches = false
                conn.setRequestProperty("Accept", "image/*")
                val code = conn.responseCode
                if (code in 300..399) {
                    url = URL(u, conn.getHeaderField("Location") ?: throw IOException("redirect without location")).toString()
                    return@repeat
                }
                if (code != 200) throw IOException("http $code")
                val type = conn.contentType.orEmpty()
                if (type.isNotEmpty() && !type.startsWith("image/") && !type.startsWith("application/octet-stream")) throw Refused(type)
                if (conn.contentLengthLong > MAX_BYTES) throw TooBig()
                val tmp = File(file.path + ".part")
                try {
                    conn.inputStream.use { input ->
                        FileOutputStream(tmp).use { out ->
                            val buf = ByteArray(16 * 1024)
                            var total = 0L
                            while (true) {
                                val n = input.read(buf)
                                if (n < 0) break
                                total += n
                                if (total > MAX_BYTES) throw TooBig()
                                out.write(buf, 0, n)
                            }
                        }
                    }
                    if (!tmp.renameTo(file)) throw IOException("rename failed")
                } finally {
                    tmp.delete()
                }
                return
            } finally {
                conn.disconnect()
            }
        }
        throw Refused("too many redirects")
    }

    private fun sha1(s: String): String =
        MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).joinToString("") { String.format(java.util.Locale.ROOT, "%02x", it) }

    companion object {
        const val MAX_BYTES = 10L * 1024 * 1024
        const val CONNECT_MS = 10_000
        const val READ_MS = 15_000
        const val MAX_REDIRECTS = 3
    }
}
