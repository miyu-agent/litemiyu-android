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
     * 要发的一张图，数据还在本机的文件 [path] 里（docs/02 第二十五节）：发的时候边读边编 base64、一段一段写进那一行（[writeJson]），
     * 不在内存里拼整张图的字符串（36 MB 的 PNG 编成 base64 有 48 MB，原来整张拼进一行 JSON，模拟器 192 MB 的堆上内存耗尽）。
     * 写出去的同 [Image]。[toJson] 整张读进内存，只给测试、小图用。
     */
    data class ImageFile(val path: String, val mimeType: String) : ContentBlock {
        override fun toJson(): JSONObject =
            jsonOf("type" to "image", "data" to kotlin.io.encoding.Base64.Default.encode(java.io.File(path).readBytes()), "mimeType" to mimeType)

        /**
         * 写成 `{"type":"image","mimeType":…,"data":"…"}`，data 一段一段写（每段 [CHUNK] 字节，3 的倍数，段和段接起来就是整张的 base64）。
         * [input] 是已经打开的文件（发之前先打开：打不开的不写这一行的任何一个字）；读到一半出错的照已经读到的收尾，这一行照旧是完整的 JSON
         * （核心收到坏图照它的规矩回错，这一轮照出错收尾，不留半行）。交回读到一半出的错（没有是 null）。
         */
        fun writeJson(w: java.io.Writer, input: java.io.InputStream): java.io.IOException? {
            w.write("{\"type\":\"image\",\"mimeType\":")
            w.write(JSONObject.quote(mimeType))
            w.write(",\"data\":\"")
            val buf = ByteArray(CHUNK)
            var failed: java.io.IOException? = null
            while (true) {
                var n = 0
                try {
                    while (n < buf.size) {
                        val k = input.read(buf, n, buf.size - n)
                        if (k < 0) break
                        n += k
                    }
                } catch (e: java.io.IOException) {
                    failed = e
                }
                if (n > 0) w.write(kotlin.io.encoding.Base64.Default.encode(buf, 0, n))
                if (n < buf.size || failed != null) break
            }
            w.write("\"}")
            return failed
        }

        companion object {
            const val CHUNK = 3 * 16 * 1024
        }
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
