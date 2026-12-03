package io.github.miyu_agent.litemiyu.media

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.webkit.MimeTypeMap
import android.widget.Toast
import androidx.core.content.FileProvider
import io.github.miyu_agent.litemiyu.R
import java.io.File

/**
 * AI 写出来的文件、带过去的附件交给别的应用（docs/02 第七节第 7 条）：「用别的应用打开」「分享」。经 FileProvider 给一个
 * `content://` 地址，只给读的权限。FileProvider 能给的目录只开了用得到的几处（`res/xml/file_paths.xml`：应用私有的工作目录、
 * 缓存里的附件、共享存储）；别处的文件（应用的配置、密钥）给不出去，说一句。
 */
object Shares {
    fun open(context: Context, path: String) {
        val uri = uriOf(context, path) ?: return
        val view = Intent(Intent.ACTION_VIEW).setDataAndType(uri, mimeOf(path)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        start(context, Intent.createChooser(view, context.getString(R.string.attach_open_with)))
    }

    /** [excludeSelf]：分享面板里不列 LiteMiyu 自己（导出的会话发给自己没有意义；只有它一个能收时系统会直接交给它）。 */
    fun share(context: Context, path: String, excludeSelf: Boolean = false) {
        val uri = uriOf(context, path) ?: return
        val send = Intent(Intent.ACTION_SEND)
            .setType(mimeOf(path))
            .putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        // 选择器本身也要能读（显示预览），权限放在 ClipData 上才会转交。
        send.clipData = ClipData.newRawUri(File(path).name, uri)
        val chooser = Intent.createChooser(send, context.getString(R.string.attach_share))
        if (excludeSelf) {
            chooser.putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, arrayOf(android.content.ComponentName(context, io.github.miyu_agent.litemiyu.MainActivity::class.java)))
        }
        start(context, chooser)
    }

    fun authority(context: Context): String = context.packageName + ".files"

    /** 照扩展名猜的类型；猜不出的是 `*` / `*`（让人自己挑应用）。 */
    fun mimeOf(path: String): String {
        val ext = path.substringAfterLast('.', "").lowercase()
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: when (ext) {
            "md", "markdown", "log", "kt", "rs", "py", "sh", "toml", "yaml", "yml" -> "text/plain"
            else -> "*/*"
        }
    }

    private fun uriOf(context: Context, path: String): Uri? {
        val file = File(path)
        if (!file.isFile) {
            toast(context, R.string.attach_file_missing)
            return null
        }
        return try {
            FileProvider.getUriForFile(context, authority(context), file)
        } catch (_: IllegalArgumentException) {
            toast(context, R.string.attach_cannot_share_here)
            null
        }
    }

    private fun start(context: Context, intent: Intent) {
        try {
            if (context !is android.app.Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            toast(context, R.string.attach_no_app)
        }
    }

    private fun toast(context: Context, res: Int) = Toast.makeText(context, res, Toast.LENGTH_SHORT).show()
}
