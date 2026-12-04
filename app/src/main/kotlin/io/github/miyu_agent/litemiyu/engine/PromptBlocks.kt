package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.acp.ContentBlock

/**
 * 一句话和它的附件拼成 session/prompt 的内容块（核心怎么收见 h24 的笔记：读 litemiyu2 `cli/acp/said.rs`）：
 * 字在最前；文件跟在后面，文字类的小文件是带内容的 `resource`，别的是 `resource_link`（核心都写成路径拼进这句话）；
 * 图片是 `image`（base64，发的时候边读边写）。地址都用 `file://` 加绝对路径（核心去掉前缀，模型看到的是路径）。
 */
object PromptBlocks {
    /**
     * 图片是 [ContentBlock.ImageFile]：发的时候才打开文件、边读边编 base64 写进那一行（不在内存里拼整张，原图最大到核心的上限
     * 40 MB，docs/02 第二十五节）。
     */
    fun build(text: String, attachments: List<Attachment>): List<ContentBlock> {
        val out = ArrayList<ContentBlock>(attachments.size + 1)
        if (text.isNotBlank() || attachments.isEmpty()) out += ContentBlock.Text(text)
        for (a in attachments) {
            if (a is Attachment.File) {
                val uri = fileUri(a.path)
                out += if (a.text != null) ContentBlock.Resource(uri, a.text, mimeOf(a.name)) else ContentBlock.ResourceLink(uri, a.name)
            }
        }
        for (a in attachments) {
            if (a is Attachment.Picture) out += ContentBlock.ImageFile(a.path, a.mimeType)
        }
        return out
    }

    /** 绝对路径写成 `file://` 地址。路径照原样（核心去掉前缀就是路径，不做百分号编码，免得中文的名字在模型那里变成一串 %E4）。 */
    fun fileUri(path: String): String = "file://$path"

    /** 内嵌的文字资源的 mimeType：认得的几种，别的是 text/plain。 */
    private fun mimeOf(name: String): String = when (name.substringAfterLast('.', "").lowercase()) {
        "md", "markdown" -> "text/markdown"
        "csv" -> "text/csv"
        "json" -> "application/json"
        "html", "htm" -> "text/html"
        else -> "text/plain"
    }
}
