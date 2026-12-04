package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.acp.ContentBlock
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.io.encoding.Base64

/** 一句话和附件拼成的内容块：字在前，文件（内嵌或链接）在中间，图片在后；地址是 file:// 加原样的路径。 */
class PromptBlocksTest {
    private val bytes = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 1, 2, 3)

    @Test
    fun textFilesAndPicturesInOrder() {
        val pic = Attachment.Picture(1, "/cache/attach/pending/pic-1.jpg", "image/jpeg", 2048, 1536, 5)
        val note = Attachment.File(2, "/storage/emulated/0/LiteMiyu/附件/笔记 🙂.md", "笔记 🙂.md", 20, "# 标题\n内容🙂")
        val pdf = Attachment.File(3, "/storage/emulated/0/LiteMiyu/附件/报告.pdf", "报告.pdf", 3_000_000)
        val blocks = PromptBlocks.build("看看这些🙂", listOf(pic, note, pdf))
        assertEquals(4, blocks.size)
        assertEquals(ContentBlock.Text("看看这些🙂"), blocks[0])
        assertEquals(ContentBlock.Resource("file:///storage/emulated/0/LiteMiyu/附件/笔记 🙂.md", "# 标题\n内容🙂", "text/markdown"), blocks[1])
        assertEquals(ContentBlock.ResourceLink("file:///storage/emulated/0/LiteMiyu/附件/报告.pdf", "报告.pdf"), blocks[2])
        // 图片发的时候才读（边读边写，[ContentBlock.ImageFile]）
        assertEquals(ContentBlock.ImageFile(pic.path, "image/jpeg"), blocks[3])
        // 交给核心的 JSON 照规范的格子。
        assertEquals("resource", blocks[1].toJson().getString("type"))
        assertEquals("file:///storage/emulated/0/LiteMiyu/附件/笔记 🙂.md", blocks[1].toJson().getJSONObject("resource").getString("uri"))
    }

    @Test
    fun onlyPicturesSendsNoEmptyText() {
        val pic = Attachment.Picture(1, "/p.png", "image/png", 10, 10, 5)
        val blocks = PromptBlocks.build("  ", listOf(pic))
        assertEquals(1, blocks.size)
        assertEquals("image/png", (blocks[0] as ContentBlock.ImageFile).mimeType)
        assertEquals(listOf(ContentBlock.Text("只有字")), PromptBlocks.build("只有字", emptyList()))
    }
}

/** 大图边读边写（docs/02 第二十五节）：一段一段编出来的 base64 接起来就是整张的；那一行是完整的 JSON，读到一半出错也是。 */
class StreamedImageTest {
    @Test
    fun theStreamedLineEqualsTheWholeOne() {
        val dir = java.nio.file.Files.createTempDirectory("lm-img").toFile()
        try {
            // 不是 3 的倍数、跨好几段的大小；名字带中文和表情
            val f = java.io.File(dir, "大图🖼️.png")
            val data = ByteArray(ContentBlock.ImageFile.CHUNK * 3 + 7) { (it * 31 + 7).toByte() }
            f.writeBytes(data)
            val block = ContentBlock.ImageFile(f.path, "image/png")
            val w = java.io.StringWriter()
            val failed = f.inputStream().use { block.writeJson(w, it) }
            assertEquals(null, failed)
            val o = org.json.JSONObject(w.toString())
            assertEquals("image", o.getString("type"))
            assertEquals("image/png", o.getString("mimeType"))
            assertArrayEquals(data, Base64.Default.decode(o.getString("data")))
            assertEquals(block.toJson().getString("data"), o.getString("data"))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun aReadErrorMidwayStillEndsTheLine() {
        val broken = object : java.io.InputStream() {
            var n = 0
            override fun read(): Int = throw java.io.IOException("盘坏了💥")
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (n > 0) throw java.io.IOException("盘坏了💥")
                n = len
                java.util.Arrays.fill(b, off, off + len, 5)
                return len
            }
        }
        val w = java.io.StringWriter()
        val failed = ContentBlock.ImageFile("/不在的.png", "image/png").writeJson(w, broken)
        assertEquals("盘坏了💥", failed?.message)
        // 照已经读到的收尾：整行照旧是一个完整的 JSON
        val o = org.json.JSONObject(w.toString())
        assertEquals(ContentBlock.ImageFile.CHUNK, Base64.Default.decode(o.getString("data")).size)
    }
}
