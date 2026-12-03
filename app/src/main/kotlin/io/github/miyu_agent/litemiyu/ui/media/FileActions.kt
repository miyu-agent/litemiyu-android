package io.github.miyu_agent.litemiyu.ui.media

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.unit.dp
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.media.ImageRef
import io.github.miyu_agent.litemiyu.media.Shares
import io.github.miyu_agent.litemiyu.ui.chat.LabelStyle
import io.github.miyu_agent.litemiyu.ui.markdown.MonoStyle
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm
import java.io.File

/**
 * 正文里点了本机的文件（Markdown 的链接指着本机的文件、行内代码写的是一个文件的绝对路径）：交给 [onFile]（出 [FileActions]）。
 * 别的地址照旧交给 [fallback]（系统的浏览器）。`file://`、绝对路径指着的不是文件（目录、不存在的）什么都不做；只认工作目录和
 * 共享存储里的（[ImageRef.classify]）。
 */
class LocalFileUriHandler(
    private val cwd: String,
    private val roots: List<String>,
    private val fallback: UriHandler,
    private val onFile: (String) -> Unit,
) : UriHandler {
    override fun openUri(uri: String) {
        val local = ImageRef.classify(uri, cwd, roots) as? ImageRef.Local
        when {
            local != null && File(local.path).isFile -> onFile(local.path)
            uri.startsWith("file://") || uri.startsWith("/") -> Unit
            else -> fallback.openUri(uri)
        }
    }
}

/** 一个本机文件能做的事（「用别的应用打开」「分享」，经 FileProvider，只给读的权限）：一个小对话框，上面是文件名和路径。 */
@Composable
fun FileActions(path: String, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val c = LocalLm.current
    val name = remember(path) { File(path).name }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(name, maxLines = 2) },
        text = {
            // 对话框是另一个窗口：测试脚本照 resource-id 找里面的项，这里也要打开。
            Column(Modifier.semantics { testTagsAsResourceId = true }.testTag("file_actions")) {
                Text(path, color = c.dim, style = MonoStyle, modifier = Modifier.padding(bottom = 12.dp))
                Action(MediaIcons.OpenExternal, stringResource(R.string.attach_open_with), "file_open") {
                    onDismiss()
                    Shares.open(context, path)
                }
                Action(MediaIcons.Share, stringResource(R.string.attach_share), "file_share") {
                    onDismiss()
                    Shares.share(context, path)
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun Action(icon: ImageVector, label: String, tag: String, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(onClick = onClick)
            .testTag(tag),
    ) {
        Icon(icon, null, tint = LocalLm.current.text, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(16.dp))
        Text(label, color = LocalLm.current.text, style = LabelStyle)
    }
}
