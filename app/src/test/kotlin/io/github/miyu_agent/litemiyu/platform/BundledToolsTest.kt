package io.github.miyu_agent.litemiyu.platform

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** 随应用带的工具放进 `<files>/litemiyu/bundled-tools/`（[BundledTools]，核心经 `LITEMIYU_BUNDLED_TOOLS` 读这个目录）。 */
class BundledToolsTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val dir by lazy { File(temp.root, "litemiyu/bundled-tools") }
    private val web = "#!/system/bin/sh\necho 联网🌐\n".toByteArray()

    @Test
    fun aToolIsWrittenExecutableAndReplacedWhenTheAppBringsANewOne() {
        assertEquals(listOf("web"), BundledTools(dir).install(mapOf("web" to web)))
        val file = File(dir, "web")
        assertEquals("#!/system/bin/sh\necho 联网🌐\n", file.readText())
        assertTrue("有执行位（核心只认有执行位的）", file.canExecute())
        assertTrue(file.canRead())
        // 同一份：不写
        assertEquals(emptyList<String>(), BundledTools(dir).install(mapOf("web" to web)))
        // 换了版本（或者被改了）：照这一版覆盖
        file.writeText("坏了")
        assertEquals(listOf("web"), BundledTools(dir).install(mapOf("web" to web)))
        assertEquals("#!/system/bin/sh\necho 联网🌐\n", file.readText())
        assertFalse("没有留下临时文件", dir.listFiles()!!.any { it.name.endsWith(".part") })
    }

    @Test
    fun aToolThisVersionNoLongerBringsGoes() {
        BundledTools(dir).install(mapOf("web" to web, "old" to web))
        BundledTools(dir).install(mapOf("web" to web))
        assertEquals(listOf("web"), dir.list()!!.sorted())
    }

    @Test
    fun badNamesAreRefused() {
        for (name in listOf("", ".hidden", "-x", "a b", "a/b", "..")) {
            assertTrue(name, runCatching { BundledTools(dir).install(mapOf(name to web)) }.isFailure)
        }
    }
}
