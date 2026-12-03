package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.acp.ContentBlock
import io.github.miyu_agent.litemiyu.acp.SessionUpdate
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 载入旧会话时重放的用户的图和文件（docs/01「载入旧会话时用户发过的图和文件」）。数据照核心 7c76e0a 在模拟器上真实发出来的
 * 样子（帮手二十八的走查记录 h28/runs/api29-64-h28/record.txt）造，路径换成带空格、中文、表情的。
 */
class ReplayPicturesTest {
    private val t = Transcript { 0L }

    private fun feed(update: String) {
        Updates.apply(SessionUpdate.parse(JSONObject(update)), t) { 0L }
    }

    private fun userText(text: String) =
        feed("""{"content":{"text":${JSONObject.quote(text)},"type":"text"},"sessionUpdate":"user_message_chunk"}""")

    private fun link(uri: String, name: String, mime: String, size: Long?) = feed(
        """{"content":{"mimeType":"$mime","name":${JSONObject.quote(name)},${size?.let { "\"size\":$it," } ?: ""}"type":"resource_link",""" +
            """"uri":${JSONObject.quote(uri)}},"sessionUpdate":"user_message_chunk"}""",
    )

    private fun answer(text: String) =
        feed("""{"content":{"text":${JSONObject.quote(text)},"type":"text"},"sessionUpdate":"agent_message_chunk"}""")

    private val dir = "/data/data/io.github.miyu_agent.litemiyu/files/litemiyu/data/sessions/01a23ae6/attachments"

    @Test
    fun resourceLinkKeepsMimeTypeAndSize() {
        val b = ContentBlock.parse(
            JSONObject("""{"mimeType":"image/png","name":"image-1.png","size":70,"type":"resource_link","uri":"file:///a/image-1.png"}"""),
        ) as ContentBlock.ResourceLink
        assertEquals("image/png", b.mimeType)
        assertEquals(70L, b.size)
        val gone = ContentBlock.parse(JSONObject("""{"mimeType":"image/png","name":"x.png","type":"resource_link","uri":"file:///x.png"}"""))
        assertNull((gone as ContentBlock.ResourceLink).size)
        // 发给核心的照旧只有 uri 和 name。
        assertEquals(
            JSONObject("""{"type":"resource_link","uri":"file:///b","name":"b"}""").toString(),
            ContentBlock.ResourceLink("file:///b", "b").toJson().toString(),
        )
    }

    @Test
    fun fileUrisDecodePercentEscapes() {
        assertEquals("/sdcard/LiteMiyu/附件/截图 1 🖼.png", FileUris.path("file:///sdcard/LiteMiyu/%E9%99%84%E4%BB%B6/%E6%88%AA%E5%9B%BE%201%20%F0%9F%96%BC.png"))
        assertEquals("/a/b.png", FileUris.path("file://localhost/a/b.png"))
        assertEquals("/a/100%.png", FileUris.path("file:///a/100%.png"))
        assertEquals("/a/%zz", FileUris.path("file:///a/%zz"))
        assertEquals("/已经/没转义.png", FileUris.path("file:///已经/没转义.png"))
        assertNull(FileUris.path("https://example.com/a.png"))
        assertNull(FileUris.path("file://relative/a.png"))
    }

    @Test
    fun textThenPicturesMakeOneBubble() {
        userText("ANDROID-WALK-IMAGE：看一下这张图 🖼")
        link("file://$dir/image-1.png", "image-1.png", "image/png", 70)
        link("file://$dir/%E6%88%AA%E5%9B%BE%202.png", "截图 2.png", "image/png", 1234)
        answer("看到了两张图 🖼")
        val user = t.snapshot().filterIsInstance<ChatItem.User>().single()
        assertEquals("ANDROID-WALK-IMAGE：看一下这张图 🖼", user.text)
        assertEquals(listOf("$dir/image-1.png", "$dir/截图 2.png"), user.pictures)
        assertEquals(2, user.images)
        assertEquals(0, user.missing)
        assertEquals(0, user.unknown)
    }

    @Test
    fun pictureOnlyMessageIsItsOwnBubble() {
        userText("第一句")
        answer("好的。")
        link("file://$dir/image-2.png", "image-2.png", "image/png", 70)
        answer("这张图里是一只鹈鹕。")
        val users = t.snapshot().filterIsInstance<ChatItem.User>()
        assertEquals(2, users.size)
        assertEquals("", users[1].text)
        assertEquals(listOf("$dir/image-2.png"), users[1].pictures)
        // 回答接在只有图的那一句下面，不接到上一句。
        val items = t.snapshot()
        assertTrue(items.indexOf(users[1]) < items.indexOfLast { it is ChatItem.Answer })
    }

    @Test
    fun pictureWithoutSizeIsGoneAndOtherTypesAreFiles() {
        userText("看看这些")
        link("file://$dir/image-3.png", "image-3.png", "image/png", null)
        link("file:///storage/emulated/0/LiteMiyu/%E9%99%84%E4%BB%B6/%E6%8A%A5%E5%91%8A.pdf", "报告.pdf", "application/pdf", 2048)
        link("file:///storage/emulated/0/gone.bin", "gone.bin", "application/octet-stream", null)
        val user = t.snapshot().filterIsInstance<ChatItem.User>().single()
        assertEquals(emptyList<String>(), user.pictures)
        assertEquals(1, user.missing)
        assertEquals(1, user.images)
        assertEquals(0, user.unknown)
        assertEquals(
            listOf(SentFile("报告.pdf", "/storage/emulated/0/LiteMiyu/附件/报告.pdf", 2048), SentFile("gone.bin", "/storage/emulated/0/gone.bin", -1)),
            user.files,
        )
    }

    @Test
    fun inlinePictureKeepsItsData() {
        feed("""{"content":{"type":"image","mimeType":"image/png","data":"iVBORw0KGgo="},"sessionUpdate":"user_message_chunk"}""")
        val user = t.snapshot().filterIsInstance<ChatItem.User>().single()
        assertEquals(listOf(ToolPicture("iVBORw0KGgo=", "image/png")), user.inline)
        assertEquals(1, user.images)
        assertEquals(0, user.unknown)
    }
}
