package io.github.miyu_agent.litemiyu.engine

/**
 * 一句话带的附件（docs/02 第七节第 6 条）。都已经落在本机的文件里：图片是缩好、转正、重新编码过的（应用的缓存里），文件是拷进了
 * 会话工作目录下 `附件/` 的那一份。[id] 在这个进程里不重（去掉时用）。
 */
sealed interface Attachment {
    val id: Long

    /** 本机文件的绝对路径。 */
    val path: String

    /** 一张图片：[mimeType] 是 `image/jpeg` 或 `image/png`，[width]、[height] 是缩好以后的像素，[bytes] 是文件的大小。 */
    data class Picture(
        override val id: Long,
        override val path: String,
        val mimeType: String,
        val width: Int,
        val height: Int,
        val bytes: Long,
    ) : Attachment

    /**
     * 一个文件：[name] 是拷过去以后的名字（重名的加了序号），[size] 是字节数。[text] 不是 null 表示它是文字类的小文件，
     * 内容随这句话内嵌给核心（`resource` 块）；别的只给路径（`resource_link` 块）。
     */
    data class File(
        override val id: Long,
        override val path: String,
        val name: String,
        val size: Long,
        val text: String? = null,
    ) : Attachment {
        override fun toString(): String = "File(id=$id, path=$path, size=$size, text=${text?.length?.let { "$it chars" }})"
    }
}

/** 用户的话里带的一个文件（气泡里画成一个小条）。 */
data class SentFile(val name: String, val path: String, val size: Long)
