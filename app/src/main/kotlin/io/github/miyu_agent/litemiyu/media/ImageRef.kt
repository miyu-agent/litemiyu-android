package io.github.miyu_agent.litemiyu.media

import java.io.File
import java.net.URI

/**
 * 回答的 Markdown 里引用的一张图（`![说明](地址)`）是哪一种（docs/02 第七节第 7 条）：
 * - 网上的（只认 `https`）：默认不加载，点了才加载（[Remote]）。自动加载等于让 AI 的输出指挥手机访问任意网址。
 * - 本机的（绝对路径、`file://`、相对工作目录的路径），并且在工作目录或者共享存储里：直接显示（[Local]）。
 * - 别的（`http`、`data:`、本机别处的路径）：不显示图，照链接写出来（[Other]）。
 */
sealed interface ImageRef {
    data class Remote(val url: String, val host: String) : ImageRef

    data class Local(val path: String) : ImageRef

    data class Other(val url: String) : ImageRef

    companion object {
        /**
         * [cwd] 是会话的工作目录；[roots] 是允许显示的本机目录（工作目录、共享存储的根），都是真实的绝对路径。
         * 本机的路径只看字面（`..` 规整掉），不看文件在不在：在不在由显示的时候去读。
         */
        fun classify(url: String, cwd: String, roots: List<String>): ImageRef {
            val u = url.trim()
            val lower = u.lowercase()
            if (lower.startsWith("https://")) {
                val host = try {
                    URI(u).host
                } catch (_: Exception) {
                    null
                }
                return if (host.isNullOrEmpty()) Other(u) else Remote(u, host)
            }
            if (lower.startsWith("http://") || lower.startsWith("data:") || (lower.contains("://") && !lower.startsWith("file://"))) {
                return Other(u)
            }
            val raw = if (lower.startsWith("file://")) decodePercent(u.substring("file://".length)) else u
            if (raw.isEmpty()) return Other(u)
            val whole = if (raw.startsWith("/")) File(raw) else File(cwd, raw)
            val path = normalize(whole.path) ?: return Other(u)
            val allowed = (roots + cwd).filter { it.isNotEmpty() }.mapNotNull { normalize(it) }
            return if (allowed.any { root -> path == root || path.startsWith("$root/") }) Local(path) else Other(u)
        }

        /** 文件名看着是图片（读工具读了它时，步骤里显示这张图）。 */
        fun isImagePath(path: String): Boolean =
            path.substringAfterLast('.', "").lowercase() in setOf("png", "jpg", "jpeg", "gif", "webp", "bmp", "heic", "heif")

        /** `/a/./b/../c` → `/a/c`；跳出了根的交回 null。 */
        internal fun normalize(path: String): String? {
            if (!path.startsWith("/")) return null
            val parts = ArrayList<String>()
            for (p in path.split('/')) {
                when (p) {
                    "", "." -> Unit
                    ".." -> if (parts.isEmpty()) return null else parts.removeAt(parts.size - 1)
                    else -> parts += p
                }
            }
            return "/" + parts.joinToString("/")
        }

        /** `file://` 地址里的百分号编码解开（`%E5%9B%BE` → 图）；解不开的原样。 */
        private fun decodePercent(s: String): String = try {
            if ('%' in s) java.net.URLDecoder.decode(s.replace("+", "%2B"), "UTF-8") else s
        } catch (_: IllegalArgumentException) {
            s
        }
    }
}
