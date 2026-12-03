package io.github.miyu_agent.litemiyu.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 回答里的图是网上的、本机的还是别的：网上的只认 https；本机的只认工作目录和共享存储里的。 */
class ImageRefTest {
    private val cwd = "/storage/emulated/0/LiteMiyu/项目 🙂"
    private val roots = listOf("/storage/emulated/0")

    private fun c(url: String) = ImageRef.classify(url, cwd, roots)

    @Test
    fun httpsIsRemoteWithItsHostAndHttpIsNotLoaded() {
        assertEquals(ImageRef.Remote("https://example.com/a/图.png?x=1", "example.com"), c("https://example.com/a/图.png?x=1"))
        assertEquals(ImageRef.Remote("HTTPS://Img.Example.org/x.jpg", "Img.Example.org"), c("HTTPS://Img.Example.org/x.jpg"))
        assertEquals(ImageRef.Other("http://example.com/a.png"), c("http://example.com/a.png"))
        assertEquals(ImageRef.Other("data:image/png;base64,AAAA"), c("data:image/png;base64,AAAA"))
        assertEquals(ImageRef.Other("ftp://x/y.png"), c("ftp://x/y.png"))
    }

    @Test
    fun localPathsResolveAgainstTheWorkingDirectory() {
        assertEquals(ImageRef.Local("$cwd/out/图表.png"), c("out/图表.png"))
        assertEquals(ImageRef.Local("$cwd/out/图表.png"), c("./out/../out/图表.png"))
        assertEquals(ImageRef.Local("/storage/emulated/0/Pictures/a.jpg"), c("/storage/emulated/0/Pictures/a.jpg"))
        assertEquals(ImageRef.Local("/storage/emulated/0/Pictures/照片 1.jpg"), c("file:///storage/emulated/0/Pictures/%E7%85%A7%E7%89%87%201.jpg"))
    }

    @Test
    fun pathsOutsideTheAllowedFoldersAreNotShown() {
        assertEquals(ImageRef.Other("/data/data/io.github.miyu_agent.litemiyu/files/litemiyu/x.png"), c("/data/data/io.github.miyu_agent.litemiyu/files/litemiyu/x.png"))
        assertEquals(ImageRef.Other("../../../../../data/x.png"), c("../../../../../data/x.png"))
        assertEquals(ImageRef.Other("/storage/emulated/01/x.png"), c("/storage/emulated/01/x.png"))
        // 没有共享存储（没给文件权限）：只认工作目录。
        val priv = "/data/user/0/pkg/files/work"
        assertEquals(ImageRef.Local("$priv/a.png"), ImageRef.classify("a.png", priv, emptyList()))
        assertEquals(ImageRef.Other("/data/user/0/pkg/files/secrets.png"), ImageRef.classify("/data/user/0/pkg/files/secrets.png", priv, emptyList()))
    }

    @Test
    fun imageFileNames() {
        assertTrue(ImageRef.isImagePath("/a/截图.PNG"))
        assertTrue(ImageRef.isImagePath("/a/b.jpeg"))
        assertFalse(ImageRef.isImagePath("/a/b.png.txt"))
        assertFalse(ImageRef.isImagePath("/a/png"))
    }
}
