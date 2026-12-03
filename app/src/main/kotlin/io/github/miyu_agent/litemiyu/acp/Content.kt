package io.github.miyu_agent.litemiyu.acp

import org.json.JSONObject

/**
 * 一块内容（规范的 ContentBlock）。发给核心的话由这几种拼成；核心发来的消息片段、工具结果里也是它。
 * 不认识的种类、缺必需格子的，读成 [Unknown]，原样留着。
 */
sealed interface ContentBlock {
    fun toJson(): JSONObject

    data class Text(val text: String) : ContentBlock {
        override fun toJson(): JSONObject = jsonOf("type" to "text", "text" to text)
    }

    /** 图片：[data] 是 base64（不带 `data:` 前缀），[mimeType] 如 `image/png`。核心认 png、jpeg、gif、webp。 */
    data class Image(val data: String, val mimeType: String, val uri: String? = null) : ContentBlock {
        override fun toJson(): JSONObject =
            jsonOf("type" to "image", "data" to data, "mimeType" to mimeType, "uri" to uri)

        override fun toString(): String = "Image(mimeType=$mimeType, base64 ${data.length} chars, uri=$uri)"
    }

    /**
     * 指向一个文件或地址的链接。发给核心时：核心把它写成路径（`file://` 去掉）拼进这句话。核心重放旧会话里用户发过的图时也用它
     * （docs/01「载入旧会话时用户发过的图和文件」）：[mimeType] 是 `image/…`，[size] 是文件的字节数，文件已经不在了时没有 [size]。
     */
    data class ResourceLink(val uri: String, val name: String, val mimeType: String? = null, val size: Long? = null) : ContentBlock {
        override fun toJson(): JSONObject =
            jsonOf("type" to "resource_link", "uri" to uri, "name" to name, "mimeType" to mimeType, "size" to size)
    }

    /** 带着内容的文本资源。核心把地址和内容拼进这句话。 */
    data class Resource(val uri: String, val text: String, val mimeType: String? = null) : ContentBlock {
        override fun toJson(): JSONObject = jsonOf(
            "type" to "resource",
            "resource" to jsonOf("uri" to uri, "text" to text, "mimeType" to mimeType),
        )
    }

    data class Unknown(val type: String?, val raw: JSONObject) : ContentBlock {
        override fun toJson(): JSONObject = raw
    }

    companion object {
        fun parse(o: JSONObject): ContentBlock {
            val type = o.str("type")
            return when (type) {
                "text" -> o.str("text")?.let { Text(it) }
                "image" -> {
                    val data = o.str("data")
                    val mime = o.str("mimeType")
                    if (data != null && mime != null) Image(data, mime, o.str("uri")) else null
                }
                "resource_link" -> {
                    val uri = o.str("uri")
                    if (uri != null) ResourceLink(uri, o.str("name") ?: uri, o.str("mimeType"), o.long("size")) else null
                }
                "resource" -> o.obj("resource")?.let { r ->
                    val uri = r.str("uri")
                    val text = r.str("text")
                    if (uri != null && text != null) Resource(uri, text, r.str("mimeType")) else null
                }
                else -> null
            } ?: Unknown(type, o)
        }
    }
}

/** 工具调用带的内容（规范的 ToolCallContent）。 */
sealed interface ToolCallContent {
    /** 一块普通内容：核心报工具结果的字时用它（`{type: "content", content: {type: "text", text}}`）。 */
    data class Content(val content: ContentBlock) : ToolCallContent

    /** 文件的改动：核心报写、改文件时用它。[oldText] 是 null 表示新文件或原来的内容不知道（核心的 write 一律写 null）。 */
    data class Diff(val path: String, val oldText: String?, val newText: String) : ToolCallContent

    /** 规范里的终端输出。核心不用（应用握手时说不支持终端）。 */
    data class Terminal(val terminalId: String) : ToolCallContent

    data class Unknown(val type: String?, val raw: JSONObject) : ToolCallContent

    companion object {
        fun parse(o: JSONObject): ToolCallContent {
            val type = o.str("type")
            return when (type) {
                "content" -> o.obj("content")?.let { Content(ContentBlock.parse(it)) }
                "diff" -> {
                    val path = o.str("path")
                    val newText = o.str("newText")
                    if (path != null && newText != null) Diff(path, o.str("oldText"), newText) else null
                }
                "terminal" -> o.str("terminalId")?.let { Terminal(it) }
                else -> null
            } ?: Unknown(type, o)
        }
    }
}

/** 工具动到的位置。核心只给读、写、改文件的绝对路径，不给行号。 */
data class ToolCallLocation(val path: String, val line: Long? = null)

internal fun parseLocations(o: JSONObject): List<ToolCallLocation>? =
    o.arr("locations")?.objects()?.mapNotNull { l -> l.str("path")?.let { ToolCallLocation(it, l.long("line")) } }

internal fun parseToolContent(o: JSONObject): List<ToolCallContent>? =
    o.arr("content")?.objects()?.map(ToolCallContent::parse)
