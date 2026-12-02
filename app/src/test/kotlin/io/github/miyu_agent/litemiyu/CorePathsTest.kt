package io.github.miyu_agent.litemiyu

import io.github.miyu_agent.litemiyu.engine.WorkDirs
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** 交给核心的目录都是真实路径：系统给的 files、cache 目录路上有符号链接（`/data/user/0` → `/data/data`），要去掉。 */
class CorePathsTest {
    private val root: File = Files.createTempDirectory("lma-paths").toFile().canonicalFile

    @After
    fun tearDown() {
        root.deleteRecursively()
    }

    /** 造一个和设备上一样的布局：真目录 data/pkg，链接 user0 → data。 */
    private fun linked(): Pair<File, File> {
        val real = File(root, "data/pkg").apply { mkdirs() }
        File(real, "files").mkdirs()
        File(real, "cache").mkdirs()
        Files.createSymbolicLink(File(root, "user0").toPath(), File(root, "data").toPath())
        return File(root, "user0/pkg/files") to File(root, "user0/pkg/cache")
    }

    @Test
    fun everyDirectoryHandedToTheCoreHasNoLinkOnTheWay() {
        val (files, cache) = linked()
        val paths = CorePaths(File(root, "lib"), files, cache)
        val env = paths.environment()
        val real = File(root, "data/pkg").path
        for (key in listOf("LITEMIYU_HOME", "HOME", "TMPDIR")) {
            val path = env.getValue(key)
            assertFalse("$key = $path", path.contains("user0"))
            assertEquals(path, File(path).canonicalPath)
            assertEquals(true, path.startsWith(real))
        }
        assertEquals("$real/files/work", WorkDirs(paths).defaultDir().path)
    }

    @Test
    fun aPathTypedByThePersonIsResolvedToo() {
        linked()
        val work = WorkDirs(CorePaths(File(root, "lib"), File(root, "data/pkg/files"), File(root, "data/pkg/cache")))
        assertEquals(File(root, "data/pkg/files").path, work.resolve(File(root, "user0/pkg/./files/../files").path))
        // 不存在的路径照样换掉能换的部分，由核心报「目录不存在」。
        assertEquals(File(root, "data/pkg/nope").path, work.resolve(File(root, "user0/pkg/nope").path))
    }
}
