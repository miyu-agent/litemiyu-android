package io.github.miyu_agent.litemiyu.platform

import io.github.miyu_agent.litemiyu.acp.arr
import io.github.miyu_agent.litemiyu.acp.bool
import io.github.miyu_agent.litemiyu.acp.objects
import io.github.miyu_agent.litemiyu.acp.str
import org.json.JSONException
import org.json.JSONObject

/**
 * 应用的版本号：「年.月.序号」（`2026.12.1`），GitHub 的标签前面多一个 `v`。只认几段数字；带后缀的（`2026.12.2-rc.1`）是预发布、
 * 试用版的写法，读不出来，不和正式版比出「更新」。少写的一段当 0。
 */
object AppVersion {
    fun parse(text: String): List<Int>? {
        val s = text.trim().removePrefix("v").removePrefix("V")
        if (s.isEmpty()) return null
        val parts = s.split('.')
        if (parts.size > 4) return null
        return parts.map { p -> if (p.isEmpty() || p.length > 9 || !p.all { it in '0'..'9' }) return null else p.toInt() }
    }

    private fun compare(a: List<Int>, b: List<Int>): Int {
        for (i in 0 until maxOf(a.size, b.size)) {
            val d = a.getOrElse(i) { 0 }.compareTo(b.getOrElse(i) { 0 })
            if (d != 0) return d
        }
        return 0
    }

    /** [a] 比 [b] 新；有一个读不出来的就不算。 */
    fun newer(a: String, b: String): Boolean {
        val x = parse(a) ?: return false
        val y = parse(b) ?: return false
        return compare(x, y) > 0
    }

    /** 是同一个版本（`v2026.12.1` 和 `2026.12.1`）；有一个读不出来的就不算。 */
    fun same(a: String, b: String): Boolean {
        val x = parse(a) ?: return false
        val y = parse(b) ?: return false
        return compare(x, y) == 0
    }
}

/** GitHub 上的一个正式版：版本号（不带 `v`）、发行页、给这台手机的安装包（没有的是 null）。 */
data class Release(val version: String, val page: String, val apk: String?) {
    /** 点「下载」打开的：有安装包就是安装包，没有就是发行页。 */
    val download: String get() = apk ?: page
}

/** 有新版时的提示：[skipped] 是人点过「跳过此版本」的（对话页上不出，设置里手动查时照样说，能取消跳过）。 */
data class UpdateOffer(val release: Release, val skipped: Boolean)

/** 设置里手动「检查更新」的结果。 */
enum class ManualCheck { IDLE, CHECKING, LATEST, FOUND, FAILED }

/** 检查更新的几条判断（不碰 Android 的接口，JVM 单元测试测它们）。 */
object UpdateRules {
    const val REPO = "miyu-agent/litemiyu-android"
    const val LATEST_URL = "https://api.github.com/repos/$REPO/releases/latest"
    private const val REPO_PREFIX = "https://github.com/$REPO/"
    const val DAY_MS = 24 * 60 * 60 * 1000L

    /** 自动查没查成（没网、被限流）以后，过多久再试：不是每回到前台都去要一次。 */
    const val RETRY_MS = 60 * 60 * 1000L

    /** 发行页上给 64 位 ARM 手机的安装包的文件名结尾（docs/05-发版.md：`LiteMiyu-<版本号>-arm64.apk`）。 */
    private const val ARM64_SUFFIX = "-arm64.apk"

    /**
     * 现在该不该自动查一次：开关开着，距上次查成满 24 小时，距上次关掉提示也满 24 小时（当天不再弹），上次没查成的过了 [RETRY_MS]。
     * 记下来的时间在将来（系统时间往回拨了）的当成很久以前。
     */
    fun due(auto: Boolean, now: Long, lastCheck: Long, lastFail: Long, closedAt: Long): Boolean {
        if (!auto) return false
        fun since(t: Long) = if (t > now) Long.MAX_VALUE else now - t
        return since(lastCheck) >= DAY_MS && since(closedAt) >= DAY_MS && since(lastFail) >= RETRY_MS
    }

    /** 对话页上出不出提示：自动检查开着、有比现在新的、没被跳过。 */
    fun showInChat(offer: UpdateOffer?, auto: Boolean): Boolean = auto && offer != null && !offer.skipped

    /**
     * 读 `releases/latest` 的回答。预发布、草稿、标签不是正式版本号的、读不懂的（出错页、被限流的说明）都是 null。
     * [abis] 是这台手机支持的 ABI（`Build.SUPPORTED_ABIS`）：支持 arm64-v8a 的才挑 arm64 的安装包。回答里的地址只认这个项目在
     * GitHub 上的（https），别的不打开：发行页换成照版本号拼出来的，安装包当没有。
     */
    fun parseLatest(body: String, abis: List<String>): Release? {
        val o = try {
            JSONObject(body)
        } catch (_: JSONException) {
            return null
        }
        if (o.bool("prerelease") == true || o.bool("draft") == true) return null
        val tag = o.str("tag_name") ?: return null
        val parts = AppVersion.parse(tag) ?: return null
        val version = parts.joinToString(".")
        val page = o.str("html_url")?.takeIf { it.startsWith(REPO_PREFIX) } ?: "${REPO_PREFIX}releases/tag/$tag"
        val apk = if ("arm64-v8a" in abis) {
            o.arr("assets")?.objects()
                ?.firstOrNull { it.str("name")?.endsWith(ARM64_SUFFIX) == true }
                ?.str("browser_download_url")
                ?.takeIf { it.startsWith(REPO_PREFIX) }
        } else {
            null
        }
        return Release(version, page, apk)
    }
}
