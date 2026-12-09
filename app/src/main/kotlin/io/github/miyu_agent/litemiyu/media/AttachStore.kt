package io.github.miyu_agent.litemiyu.media

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import io.github.miyu_agent.litemiyu.acp.PictureLimits
import io.github.miyu_agent.litemiyu.engine.Attachment
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream

/**
 * 附件落到哪：应用缓存下的 `attach/`（[root]）里，`pending/` 放编好的图（还没发、发出去以后还显示着的），`camera/` 放相机拍的原图
 * （编好以后删掉），`web/` 放点了加载的网上的图；文件拷进会话工作目录下的 `附件/`。都在后台线程上调。
 */
class AttachStore(private val resolver: ContentResolver, val root: File) {
    val pending = File(root, "pending")
    val camera = File(root, "camera")
    val web = File(root, "web")

    /** 粘贴、输入法、拖进来、分享进来的图的原样拷贝（编好以后删掉，[spool]）。 */
    val incoming = File(root, "incoming")

    /** 应用起来时：上次留下的图（没发的、发过的、相机的、网上的、拷进来还没编的）都清掉。只删这几个目录里的文件，不删目录本身。 */
    fun clearLeftovers() {
        for (dir in listOf(pending, camera, web, incoming)) {
            dir.mkdirs()
            dir.listFiles()?.forEach { if (it.isFile) it.delete() }
        }
    }

    /**
     * 核心收图的上限（握手的 `picture`）：应用起来时还没有核心，由 Application 接上 `Engine` 以后换成读它的（没握手、旧核心照
     * [PictureLimits.OLD_CORE]）。附上的那一刻读一次。
     */
    @Volatile
    var limits: () -> PictureLimits = { PictureLimits.OLD_CORE }

    /** 编好的一张图；[firstFrame]：原来会动、超了上限，只留了第一帧（[ImageCodec.Prepared.firstFrame]）。 */
    data class Stored(val picture: Attachment.Picture, val firstFrame: Boolean)

    /** 一张图编好放进 `pending/`（缩到核心的上限以内，[ImageCodec.prepare]）。 */
    fun picture(id: Long, uri: Uri): Stored {
        pending.mkdirs()
        // 大小只用来先认出超过核心上限的（不用读两遍）；查不到的写完再看
        val size = if (uri.scheme == "file") uri.path?.let { File(it).length() } ?: -1L else describe(uri).second
        val open = ImageCodec.opener(resolver, uri)
        val p = ImageCodec.prepare(open, File(pending, "pic-$id"), uri.toString(), limits(), size) { mime -> ImageCheck.complete(resolver, uri, open, mime) }
        return Stored(Attachment.Picture(id, p.file.path, p.mimeType, p.width, p.height, p.file.length()), p.firstFrame)
    }

    /** 打开别的应用给的地址（读权限只在这一下有效的，当场打开，[spool] 在后台读完）。 */
    fun open(uri: Uri): InputStream = resolver.openInputStream(uri) ?: throw IOException("cannot open $uri")

    /** 把 [input] 原样拷进 `incoming/` 下面一个新文件（读完关掉）；拷到一半出错的删掉。 */
    fun spool(id: Long, input: InputStream): File {
        incoming.mkdirs()
        val f = File(incoming, "in-$id")
        try {
            input.use { i -> FileOutputStream(f).use { o -> i.copyTo(o, 64 * 1024) } }
        } catch (e: IOException) {
            f.delete()
            throw e
        }
        return f
    }

    /** 相机要一个文件来写：`camera/` 下面一个新的。 */
    fun cameraFile(id: Long): File {
        camera.mkdirs()
        return File(camera, "photo-$id.jpg")
    }

    /** 名字、大小（大小取不到的是 -1）。 */
    fun describe(uri: Uri): Pair<String, Long> {
        var name: String? = null
        var size = -1L
        try {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val n = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val s = c.getColumnIndex(OpenableColumns.SIZE)
                    if (n >= 0 && !c.isNull(n)) name = c.getString(n)
                    if (s >= 0 && !c.isNull(s)) size = c.getLong(s)
                }
            }
        } catch (_: RuntimeException) {
            // 有的提供者不给查：名字用地址的最后一段。
        }
        return (name ?: uri.lastPathSegment?.substringAfterLast('/') ?: "file") to size
    }

    /**
     * 拷进 [cwd] 下的 `附件/`（没有就建），重名的加序号。文字类的小文件顺带留下内容（内嵌给核心）。拷到一半出错的删掉。
     */
    fun copyFile(id: Long, uri: Uri, displayName: String, cwd: String): Attachment.File {
        val target = newTarget(cwd, displayName)
        val name = target.name
        val head = ByteArrayOutputStream()
        var total = 0L
        try {
            (resolver.openInputStream(uri) ?: throw IOException("cannot open $uri")).use { input ->
                FileOutputStream(target).use { out ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        if (total <= AttachRules.EMBED_MAX) head.write(buf, 0, minOf(n.toLong(), AttachRules.EMBED_MAX + 1 - total).toInt())
                        total += n
                        out.write(buf, 0, n)
                    }
                }
            }
        } catch (e: IOException) {
            target.delete()
            throw e
        }
        val text = if (total <= AttachRules.EMBED_MAX) AttachRules.textOrNull(head.toByteArray()) else null
        return Attachment.File(id, target.path, name, total, text)
    }

    /** 太长的字（[Incoming.isLongText]）整段写成 [cwd] 下 `附件/` 里的一个 UTF-8 文本文件，同 [copyFile] 的重名、内嵌规矩。 */
    fun writeText(id: Long, text: String, displayName: String, cwd: String): Attachment.File {
        val target = newTarget(cwd, displayName)
        val bytes = text.toByteArray(Charsets.UTF_8)
        try {
            target.writeBytes(bytes)
        } catch (e: IOException) {
            target.delete()
            throw e
        }
        val embed = if (bytes.size <= AttachRules.EMBED_MAX) AttachRules.textOrNull(bytes) else null
        return Attachment.File(id, target.path, target.name, bytes.size.toLong(), embed)
    }

    /** `附件/` 下一个还不存在的文件（文件夹没有就建，重名的加序号）。 */
    private fun newTarget(cwd: String, displayName: String): File {
        val dir = File(cwd, AttachRules.FOLDER)
        if (!dir.isDirectory && !dir.mkdirs()) throw IOException("cannot create ${dir.path}")
        return File(dir, AttachRules.uniqueName(AttachRules.safeName(displayName)) { File(dir, it).exists() })
    }

    /** 去掉了的附件：图删掉编好的那份；文件删掉拷过去的那份（是这里拷的）。 */
    fun discard(a: Attachment) {
        File(a.path).delete()
    }
}
