package io.github.miyu_agent.litemiyu.linux

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 发行版表：随应用带的那份读得出来、数对得上；写坏的表读不进来。 */
class DistroTableTest {
    /** 单元测试的工作目录是 app 模块的目录（Gradle 的默认）。 */
    private val asset = File("src/main/assets/linux/distros.json")

    @Test
    fun shippedTableParses() {
        assertTrue("run from the app module: ${File(".").absolutePath}", asset.isFile)
        val table = DistroTable.parse(asset.readText())
        // 先后：推荐的 Ubuntu、和它一家的 Debian、最小的 Alpine（帮手六十四加了 Debian）
        assertEquals(listOf("ubuntu", "debian", "alpine"), table.distros.map { it.id })
        assertEquals(listOf("ubuntu"), table.distros.filter { it.recommended }.map { it.id })

        val alpine = table["alpine"]!!
        assertEquals("apk", alpine.packageManager)
        assertEquals("3.25.0", alpine.version)
        assertEquals("tar.gz", alpine.format)
        assertEquals(setOf("arm64-v8a", "armeabi-v7a", "x86_64"), alpine.downloads.keys)
        assertEquals(
            "https://dl-cdn.alpinelinux.org/alpine/v3.25/releases/aarch64/alpine-minirootfs-3.25.0-aarch64.tar.gz",
            alpine.url("arm64-v8a"),
        )
        assertEquals("d5b86450b26f7c28fd3a9384615e5b7054d1fb16addcabd8444478598dfb7672", alpine.downloads.getValue("arm64-v8a").sha256)
        assertEquals(4043683L, alpine.downloads.getValue("arm64-v8a").size)
        assertEquals(3195619L, alpine.downloads.getValue("armeabi-v7a").size)
        assertEquals(3715252L, alpine.downloads.getValue("x86_64").size)
        assertEquals("https://mirror.example/alpine/v3.25/releases/x86_64/alpine-minirootfs-3.25.0-x86_64.tar.gz", alpine.url("x86_64", "https://mirror.example/alpine/"))
        assertTrue(alpine.summary.zh.isNotEmpty() && alpine.summary.en.isNotEmpty())

        // Ubuntu：arm64、x86_64 填了（官方 SHA256SUMS），armhf 还没核对，算还没填好
        val ubuntu = table["ubuntu"]!!
        assertEquals("apt", ubuntu.packageManager)
        assertEquals(setOf("arm64-v8a", "x86_64"), ubuntu.downloads.keys)
        assertEquals(35092106L, ubuntu.downloads.getValue("arm64-v8a").size)
        assertEquals(setOf("armeabi-v7a"), ubuntu.pendingAbis)
        assertNull(ubuntu.abiFor(listOf("armeabi-v7a")))
        assertEquals("arm64-v8a", ubuntu.abiFor(listOf("arm64-v8a")))
        assertEquals("x86_64", alpine.abiFor(listOf("riscv64", "x86_64", "arm64-v8a")))
    }

    @Test
    fun debianAndTheMeasuredSizes() {
        val table = DistroTable.parse(asset.readText())
        val debian = table["debian"]!!
        assertEquals("apt", debian.packageManager)
        assertEquals("13.8", debian.version)
        assertEquals(setOf("arm64-v8a", "x86_64"), debian.downloads.keys)
        // 地址固定提交号（分支会前进，旧的层会被换掉）；校验值是 OCI 清单里的层摘要，2026-12-04 下载核对过
        assertEquals(
            "https://raw.githubusercontent.com/debuerreotype/docker-debian-artifacts/657d5664bd8e7d6833fa48225b8110774cc17666/trixie/slim/oci/blobs/rootfs.tar.gz",
            debian.url("arm64-v8a"),
        )
        assertEquals("48fb00926fe468d83ca04ee6775f36350d17e0f328dfcb03aadb5de0c52ae3f6", debian.downloads.getValue("arm64-v8a").sha256)
        assertEquals(30198034L, debian.downloads.getValue("arm64-v8a").size)
        assertEquals("40748add9f4f6f944f334cbfc286590d6e93f60fb06f6ee7ffa1b894080ad861", debian.downloads.getValue("x86_64").sha256)
        assertEquals(29842182L, debian.downloads.getValue("x86_64").size)
        for (d in table.distros) {
            // 给人看的大小只从数里来（界面照这几个数写），说明里不再写一遍
            assertTrue(d.id, (d.installedBytes ?: 0) > 0 && (d.toolsBytes ?: 0) > 0)
            assertFalse(d.id, d.summary.zh.contains("MB") || d.summary.en.contains("MB"))
        }
    }

    private fun demo(change: (JSONObject) -> Unit): String {
        val root = LinuxFixture.tableJson("demo", "a".repeat(64), 10, "tar.gz", 100, JSONArray())
        change(root.getJSONArray("distros").getJSONObject(0))
        return root.toString()
    }

    @Test
    fun localizedTextKeepsChineseAndEmoji() {
        val d = DistroTable.parse(demo {}).distros.single()
        assertEquals("演示 Linux 🐧", d.name.pick("zh"))
        assertEquals("Demo Linux", d.name.pick("en"))
        // 没有这种语言的（繁体）用英文，不拿简体顶
        assertEquals("Demo Linux", d.name.pick("zh-Hant"))
        assertEquals("测试用的，带表情 ✅", d.summary.zh)
        assertEquals(mapOf("DEMO" to "演示"), d.env)
        assertFalse(d.recommended)
    }

    @Test
    fun badTablesAreRefused() {
        val bad = listOf<(JSONObject) -> Unit>(
            { it.put("id", "Bad.Id") },
            { it.put("packageManager", "yum") },
            { it.put("mirror", "http://insecure.example") },
            { it.put("unpackedBytes", 0) },
            { it.getJSONObject("abis").put("riscv64", JSONObject()) },
            { it.getJSONObject("abis").getJSONObject("x86_64").put("sha256", "XYZ") },
            { it.getJSONObject("abis").getJSONObject("x86_64").put("path", "no-slash") },
            { it.getJSONObject("abis").getJSONObject("x86_64").put("size", -1) },
            { it.put("files", JSONArray().put(JSONObject().put("path", "../etc/x").put("text", "坏"))) },
            { it.put("files", JSONArray().put(JSONObject().put("path", "/etc/x").put("text", "坏"))) },
            { it.put("files", JSONArray().put(JSONObject().put("path", "etc/x").put("text", "t").put("mode", "999"))) },
            { it.put("env", JSONObject().put("BAD-NAME", "x")) },
            { it.remove("summary") },
        )
        for ((i, change) in bad.withIndex()) {
            assertThrows("case $i", IllegalArgumentException::class.java) { DistroTable.parse(demo(change)) }
        }
        assertThrows(IllegalArgumentException::class.java) { DistroTable.parse("不是 JSON") }
        assertThrows(IllegalArgumentException::class.java) { DistroTable.parse("""{"schema":2,"distros":[]}""") }
        val twice = JSONObject(demo {}).also { root -> root.getJSONArray("distros").put(root.getJSONArray("distros").getJSONObject(0)) }
        assertThrows(IllegalArgumentException::class.java) { DistroTable.parse(twice.toString()) }
    }
}
