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
        val blocks = PromptBlocks.build("看看这些🙂", listOf(pic, note, pdf)) { path ->
            assertEquals(pic.path, path)
            bytes
        }
        assertEquals(4, blocks.size)
        assertEquals(ContentBlock.Text("看看这些🙂"), blocks[0])
        assertEquals(ContentBlock.Resource("file:///storage/emulated/0/LiteMiyu/附件/笔记 🙂.md", "# 标题\n内容🙂", "text/markdown"), blocks[1])
        assertEquals(ContentBlock.ResourceLink("file:///storage/emulated/0/LiteMiyu/附件/报告.pdf", "报告.pdf"), blocks[2])
        val image = blocks[3] as ContentBlock.Image
        assertEquals("image/jpeg", image.mimeType)
        assertArrayEquals(bytes, Base64.Default.decode(image.data))
        // 交给核心的 JSON 照规范的格子。
        assertEquals("resource", blocks[1].toJson().getString("type"))
        assertEquals("file:///storage/emulated/0/LiteMiyu/附件/笔记 🙂.md", blocks[1].toJson().getJSONObject("resource").getString("uri"))
        assertEquals(image.data, blocks[3].toJson().getString("data"))
    }

    @Test
    fun onlyPicturesSendsNoEmptyText() {
        val pic = Attachment.Picture(1, "/p.png", "image/png", 10, 10, 5)
        val blocks = PromptBlocks.build("  ", listOf(pic)) { bytes }
        assertEquals(1, blocks.size)
        assertEquals("image/png", (blocks[0] as ContentBlock.Image).mimeType)
        assertEquals(listOf(ContentBlock.Text("只有字")), PromptBlocks.build("只有字", emptyList()) { error("no read") })
    }
}
