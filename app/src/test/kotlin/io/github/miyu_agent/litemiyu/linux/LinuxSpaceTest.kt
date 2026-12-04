package io.github.miyu_agent.litemiyu.linux

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File

/** 装一个发行版要多少空间、还差多少（引导和设置页的「空间不够」只从这里取）。 */
class LinuxSpaceTest {
    private val table = DistroTable.parse(File("src/main/assets/linux/distros.json").readText())
    private val ubuntu = table["ubuntu"]!!
    private val arm = listOf("arm64-v8a", "armeabi-v7a")

    @Test
    fun needCountsTheRestOfTheDownloadTheTreeAndTheTools() {
        val s = LinuxSpace.sizes(ubuntu, arm)
        assertEquals(35092106L, s.download)
        val tree = maxOf(ubuntu.unpackedBytes, s.installed)
        val r = LinuxSpace.RESERVE
        assertEquals(35092106L + tree + r, LinuxSpace.need(ubuntu, arm, have = 0, withTools = false))
        assertEquals(35092106L - 1000 + tree + s.tools!! + r, LinuxSpace.need(ubuntu, arm, have = 1000, withTools = true))
        // 已经装好、只差 Python 和 git
        assertEquals(s.tools + r, LinuxSpace.need(ubuntu, arm, have = 0, withTools = true, installed = true))
    }

    @Test
    fun shortBySaysHowMuchIsMissing() {
        assertNull(LinuxSpace.shortBy(need = 100, free = 100))
        assertEquals(40L, LinuxSpace.shortBy(need = 100, free = 60))
    }

    @Test
    fun aPhoneWithoutABuildHasNoDownload() {
        // Ubuntu 的 armhf 还没填：只有 armeabi-v7a 的手机没有下载
        assertNull(LinuxSpace.sizes(ubuntu, listOf("armeabi-v7a")).download)
        assertEquals(maxOf(ubuntu.unpackedBytes, ubuntu.installedBytes!!) + LinuxSpace.RESERVE, LinuxSpace.need(ubuntu, listOf("armeabi-v7a"), 0, false))
    }
}
