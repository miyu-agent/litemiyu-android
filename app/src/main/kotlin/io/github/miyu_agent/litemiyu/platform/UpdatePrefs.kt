package io.github.miyu_agent.litemiyu.platform

import android.content.Context
import android.os.Build
import io.github.miyu_agent.litemiyu.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** [UpdateStore] 存在应用自己的 SharedPreferences「update」里（不是核心的配置）。 */
class PrefsUpdateStore(context: Context) : UpdateStore {
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    override var auto: Boolean
        get() = prefs.getBoolean(KEY_AUTO, true)
        set(v) = prefs.edit().putBoolean(KEY_AUTO, v).apply()
    override var lastCheck: Long
        get() = prefs.getLong(KEY_LAST_CHECK, 0)
        set(v) = prefs.edit().putLong(KEY_LAST_CHECK, v).apply()
    override var lastFail: Long
        get() = prefs.getLong(KEY_LAST_FAIL, 0)
        set(v) = prefs.edit().putLong(KEY_LAST_FAIL, v).apply()
    override var closedAt: Long
        get() = prefs.getLong(KEY_CLOSED_AT, 0)
        set(v) = prefs.edit().putLong(KEY_CLOSED_AT, v).apply()
    override var skipped: String?
        get() = prefs.getString(KEY_SKIPPED, null)
        set(v) = prefs.edit().apply { if (v == null) remove(KEY_SKIPPED) else putString(KEY_SKIPPED, v) }.apply()
    override var found: Release?
        get() {
            val version = prefs.getString(KEY_FOUND_VERSION, null) ?: return null
            val page = prefs.getString(KEY_FOUND_PAGE, null) ?: return null
            return Release(version, page, prefs.getString(KEY_FOUND_APK, null))
        }
        set(v) {
            prefs.edit().apply {
                if (v == null) {
                    remove(KEY_FOUND_VERSION).remove(KEY_FOUND_PAGE).remove(KEY_FOUND_APK)
                } else {
                    putString(KEY_FOUND_VERSION, v.version).putString(KEY_FOUND_PAGE, v.page)
                    if (v.apk == null) remove(KEY_FOUND_APK) else putString(KEY_FOUND_APK, v.apk)
                }
            }.apply()
        }

    /** 现在的版本：正式包就是 [BuildConfig.VERSION_NAME]；debug 包里可以临时当成别的（[debugVersion]），实测「有新版」用。 */
    fun current(): String =
        if (BuildConfig.DEBUG) prefs.getString(KEY_DEBUG_VERSION, null) ?: BuildConfig.VERSION_NAME else BuildConfig.VERSION_NAME

    /**
     * 只在 debug 包里起作用：把现在的版本临时当成 [v]（空的取消），同时清掉上次查的时间、关掉、跳过、查到的，下次回到前台照新装的一样查。
     * 正式版的版本号不变。
     */
    fun debugVersion(v: String) {
        if (!BuildConfig.DEBUG) return
        prefs.edit().apply {
            if (v.isEmpty()) remove(KEY_DEBUG_VERSION) else putString(KEY_DEBUG_VERSION, v)
            remove(KEY_LAST_CHECK).remove(KEY_LAST_FAIL).remove(KEY_CLOSED_AT).remove(KEY_SKIPPED)
            remove(KEY_FOUND_VERSION).remove(KEY_FOUND_PAGE).remove(KEY_FOUND_APK)
        }.commit()
    }

    companion object {
        private const val PREFS = "update"
        private const val KEY_AUTO = "auto"
        private const val KEY_LAST_CHECK = "last_check"
        private const val KEY_LAST_FAIL = "last_fail"
        private const val KEY_CLOSED_AT = "closed_at"
        private const val KEY_SKIPPED = "skipped"
        private const val KEY_FOUND_VERSION = "found_version"
        private const val KEY_FOUND_PAGE = "found_page"
        private const val KEY_FOUND_APK = "found_apk"
        private const val KEY_DEBUG_VERSION = "debug_version"
    }
}

/**
 * 向 GitHub 要最新的正式版（[UpdateRules.LATEST_URL]，不带登录、不带任何个人的东西；GitHub 要求有 User-Agent，写应用的名字）。
 * 回 200 交回原文，别的（没网、超时、被限流、404）都是 null。在 IO 线程上跑。
 */
object GitHubLatest {
    private const val CONNECT_TIMEOUT_MS = 10_000
    private const val READ_TIMEOUT_MS = 15_000

    /** 回答最多读这么多（现在一版约 6 KB；发布说明再长也够）。 */
    private const val MAX_BYTES = 1 shl 20

    suspend fun fetch(): String? = withContext(Dispatchers.IO) {
        val connection = try {
            URL(UpdateRules.LATEST_URL).openConnection() as HttpURLConnection
        } catch (_: IOException) {
            return@withContext null
        }
        try {
            connection.connectTimeout = CONNECT_TIMEOUT_MS
            connection.readTimeout = READ_TIMEOUT_MS
            connection.setRequestProperty("Accept", "application/vnd.github+json")
            connection.setRequestProperty("User-Agent", "LiteMiyu-Android")
            if (connection.responseCode != HttpURLConnection.HTTP_OK) return@withContext null
            val bytes = connection.inputStream.use { it.readNBytesCompat(MAX_BYTES + 1) }
            if (bytes.size > MAX_BYTES) null else String(bytes, Charsets.UTF_8)
        } catch (_: IOException) {
            null
        } finally {
            connection.disconnect()
        }
    }

    /** InputStream.readNBytes 要 API 33；这里自己读。 */
    private fun java.io.InputStream.readNBytesCompat(limit: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(8192)
        while (out.size() < limit) {
            val n = read(buf, 0, minOf(buf.size, limit - out.size()))
            if (n < 0) break
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    /** 这台手机支持的 ABI（挑安装包用）。 */
    fun abis(): List<String> = Build.SUPPORTED_ABIS.toList()
}
