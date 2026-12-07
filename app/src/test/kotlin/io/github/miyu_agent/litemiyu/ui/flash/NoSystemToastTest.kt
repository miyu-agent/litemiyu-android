package io.github.miyu_agent.litemiyu.ui.flash

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 提示只走 [Flash]（docs/02 第四节「提示」：系统的 Toast 出在屏幕底下，挡住最新的内容和输入框）。源码里谁直接用了系统的 Toast、
 * Snackbar 就红；唯一的例外是 `Flash.kt` 里页面不在前台时的退路。
 */
class NoSystemToastTest {
    private val src = File("src/main/kotlin")

    @Test
    fun onlyFlashUsesTheSystemToast() {
        assertTrue("找不到源码目录 ${src.absolutePath}", src.isDirectory)
        val found = mutableListOf<String>()
        val pattern = Regex("""\bToast\s*\.\s*makeText\b|\bimport\s+android\.widget\.Toast\b|\bSnackbar(Host)?\b""")
        src.walkTopDown().filter { it.isFile && (it.extension == "kt" || it.extension == "java") }.forEach { f ->
            f.readLines().forEachIndexed { i, line ->
                if (pattern.containsMatchIn(line)) found += "${f.relativeTo(src).invariantSeparatorsPath}:${i + 1}"
            }
        }
        val allowed = found.filter { it.startsWith("io/github/miyu_agent/litemiyu/ui/flash/Flash.kt:") }
        assertEquals("直接用了系统的 Toast（改用 Flash.show）：${found - allowed.toSet()}", allowed, found)
        // 退路那一处还在（import 一行、makeText 一行）
        assertEquals(2, allowed.size)
    }
}
