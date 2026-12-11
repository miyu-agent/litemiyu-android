package io.github.miyu_agent.litemiyu.platform

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 检查更新里不碰 Android 的几条判断：版本号怎么比、什么时候该查、GitHub 的回答怎么读（录下来的样例，不联网）。 */
class UpdateRulesTest {
    private fun sample(name: String): String =
        checkNotNull(javaClass.getResourceAsStream("/update/$name")) { "missing $name" }.bufferedReader(Charsets.UTF_8).readText()

    @Test
    fun versionsCompareAsYearMonthSerialNumbersNotAsText() {
        assertTrue(AppVersion.newer("2026.12.2", "2026.12.1"))
        assertTrue(AppVersion.newer("2026.12.10", "2026.12.9"))
        assertTrue(AppVersion.newer("2027.1.0", "2026.12.9"))
        assertTrue(AppVersion.newer("2026.12.1", "2026.11.30"))
        assertFalse(AppVersion.newer("2026.12.1", "2026.12.1"))
        assertFalse(AppVersion.newer("2026.12.0", "2026.12.1"))
        // 标签带 v 的去掉 v 再比；少写的一段当 0
        assertTrue(AppVersion.newer("v2026.12.2", "2026.12.1"))
        assertFalse(AppVersion.newer("2026.12", "2026.12.0"))
        assertTrue(AppVersion.same("v2026.12.1", "2026.12.1"))
        assertTrue(AppVersion.same("2026.12", "2026.12.0"))
        assertFalse(AppVersion.same("2026.12.1", "2026.12.2"))
    }

    @Test
    fun versionsThatAreNotPlainNumbersAreNeverNewer() {
        // 预发布、试用版的写法（带后缀）不当成正式版，也不和正式版比出「更新」
        assertNull(AppVersion.parse("2026.12.2-rc.1"))
        assertNull(AppVersion.parse("v2026.12.2-beta"))
        assertNull(AppVersion.parse(""))
        assertNull(AppVersion.parse("latest"))
        assertNull(AppVersion.parse("2026..1"))
        assertFalse(AppVersion.newer("2026.12.2-rc.1", "2026.12.1"))
        assertFalse(AppVersion.newer("2026.12.2", "nonsense"))
        assertFalse(AppVersion.same("x", "x"))
    }

    @Test
    fun autoCheckAtMostOncePerDayAndOnlyWhenSwitchedOn() {
        val day = UpdateRules.DAY_MS
        val now = 100 * day
        // 从没查过：查
        assertTrue(UpdateRules.due(auto = true, now = now, lastCheck = 0, lastFail = 0, closedAt = 0))
        // 开关关着：不查
        assertFalse(UpdateRules.due(auto = false, now = now, lastCheck = 0, lastFail = 0, closedAt = 0))
        // 不到 24 小时：不查；满 24 小时：查
        assertFalse(UpdateRules.due(auto = true, now = now, lastCheck = now - day + 1, lastFail = 0, closedAt = 0))
        assertTrue(UpdateRules.due(auto = true, now = now, lastCheck = now - day, lastFail = 0, closedAt = 0))
        // 关掉提示以后 24 小时里不再查（当天不再弹）
        assertFalse(UpdateRules.due(auto = true, now = now, lastCheck = now - 2 * day, lastFail = 0, closedAt = now - 60_000))
        assertTrue(UpdateRules.due(auto = true, now = now, lastCheck = now - 2 * day, lastFail = 0, closedAt = now - day))
        // 上次没查成：一小时以后再试，不是每回到前台都去要
        assertFalse(UpdateRules.due(auto = true, now = now, lastCheck = now - 2 * day, lastFail = now - 60_000, closedAt = 0))
        assertTrue(UpdateRules.due(auto = true, now = now, lastCheck = now - 2 * day, lastFail = now - UpdateRules.RETRY_MS, closedAt = 0))
        // 系统时间往回拨了（上次的时间在将来）：当成该查了，免得一直不查
        assertTrue(UpdateRules.due(auto = true, now = now, lastCheck = now + day, lastFail = 0, closedAt = 0))
    }

    @Test
    fun readsTheRecordedLatestReleaseAndPicksTheArm64Package() {
        val r = checkNotNull(UpdateRules.parseLatest(sample("latest-v2026.12.1.json"), listOf("arm64-v8a", "armeabi-v7a")))
        assertEquals("2026.12.1", r.version)
        assertEquals("https://github.com/miyu-agent/litemiyu-android/releases/tag/v2026.12.1", r.page)
        assertEquals("https://github.com/miyu-agent/litemiyu-android/releases/download/v2026.12.1/LiteMiyu-2026.12.1-arm64.apk", r.apk)
        assertEquals(r.apk, r.download)
    }

    @Test
    fun withoutAMatchingPackageTheDownloadIsTheReleasePage() {
        // 32 位、x86 的设备：发行页上没有给它的安装包，打开发行页
        val r = checkNotNull(UpdateRules.parseLatest(sample("latest-v2026.12.1.json"), listOf("x86_64")))
        assertNull(r.apk)
        assertEquals(r.page, r.download)
    }

    @Test
    fun preReleasesErrorsAndBrokenAnswersAreNotUpdates() {
        assertNull(UpdateRules.parseLatest(sample("latest-v2026.12.1-prerelease.json"), listOf("arm64-v8a")))
        assertNull(UpdateRules.parseLatest(sample("notfound.json"), listOf("arm64-v8a")))
        assertNull(UpdateRules.parseLatest("<html>rate limited</html>", listOf("arm64-v8a")))
        assertNull(UpdateRules.parseLatest("""{"tag_name":"v2026.12.2","draft":true}""", listOf("arm64-v8a")))
        assertNull(UpdateRules.parseLatest("""{"tag_name":"v2026.12.2-rc.1"}""", listOf("arm64-v8a")))
    }

    @Test
    fun linksOutsideTheProjectAreNotOpened() {
        // 回答里的地址只认这个项目在 GitHub 上的；别的换成照版本号拼出来的发行页、不给安装包
        val json = """{"tag_name":"v2026.12.2","prerelease":false,"html_url":"https://example.com/x",
            "assets":[{"name":"LiteMiyu-2026.12.2-arm64.apk","browser_download_url":"http://example.com/a.apk"}]}"""
        val r = checkNotNull(UpdateRules.parseLatest(json, listOf("arm64-v8a")))
        assertEquals("https://github.com/miyu-agent/litemiyu-android/releases/tag/v2026.12.2", r.page)
        assertNull(r.apk)
    }
}
