package io.github.miyu_agent.litemiyu.media

import android.content.Context
import java.io.File

/**
 * 导出的 Markdown 落成文件交给系统的分享面板：只写在应用自己的缓存目录 `cache/exports/` 下（FileProvider 只开这一处给别的应用读，
 * `res/xml/file_paths.xml`），不要存储权限。每次写之前删掉上一次留下的（只删这个目录里的文件），不越攒越多。
 */
object ExportFiles {
    fun write(context: Context, name: String, text: String): File {
        val dir = File(context.cacheDir, "exports")
        dir.mkdirs()
        dir.listFiles()?.forEach { if (it.isFile) it.delete() }
        val file = File(dir, "$name.md")
        file.writeText(text, Charsets.UTF_8)
        return file
    }
}
