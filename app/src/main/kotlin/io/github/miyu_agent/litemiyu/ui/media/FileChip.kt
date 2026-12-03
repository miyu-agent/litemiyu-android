package io.github.miyu_agent.litemiyu.ui.media

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.media.AttachRules
import io.github.miyu_agent.litemiyu.media.Shares
import io.github.miyu_agent.litemiyu.ui.LmIcons
import io.github.miyu_agent.litemiyu.ui.chat.LabelStyle
import io.github.miyu_agent.litemiyu.ui.chat.SmallStyle
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm

/**
 * 一个文件的小条：文件图标、名字、大小（[size] 小于 0 不写）。[working] 为真时大小那里写「正在处理」；
 * [onRemove] 不是 null 时右边有一个叉（附件区里）；[path] 不是 null 时点了出 [FileMenu]（用别的应用打开、分享）。
 */
@Composable
fun FileChip(
    name: String,
    size: Long,
    modifier: Modifier = Modifier,
    path: String? = null,
    working: Boolean = false,
    onRemove: (() -> Unit)? = null,
    container: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
) {
    val c = LocalLm.current
    var menu by remember { mutableStateOf(false) }
    Box(modifier) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .widthIn(max = 260.dp)
                .heightIn(min = 52.dp)
                .background(container, ChipShape)
                .then(if (path != null) Modifier.clickable(onClickLabel = stringResource(R.string.attach_file_actions)) { menu = true } else Modifier)
                .padding(start = 10.dp, end = if (onRemove != null) 2.dp else 12.dp, top = 6.dp, bottom = 6.dp),
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.size(34.dp).background(c.accent.copy(alpha = 0.14f), RoundedCornerShape(8.dp)),
            ) { Icon(MediaIcons.File, null, tint = c.accent, modifier = Modifier.size(20.dp)) }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f, fill = false)) {
                Text(name, color = c.text, style = LabelStyle, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
                val sub = when {
                    working -> stringResource(R.string.attach_working)
                    size >= 0 -> AttachRules.sizeLabel(size)
                    else -> null
                }
                if (sub != null) Text(sub, color = c.dim, style = SmallStyle, maxLines = 1)
            }
            if (onRemove != null) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(40.dp)
                        .clickable(onClickLabel = stringResource(R.string.attach_remove), onClick = onRemove)
                        .testTag("attach_remove"),
                ) { Icon(LmIcons.Close, stringResource(R.string.attach_remove), tint = c.dim, modifier = Modifier.size(16.dp)) }
            }
        }
        if (path != null) FileMenu(path, menu) { menu = false }
    }
}

/** 一个文件的小菜单：用别的应用打开、分享（经 FileProvider，只给读的权限）。 */
@Composable
fun FileMenu(path: String, expanded: Boolean, onDismiss: () -> Unit) {
    val context = LocalContext.current
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        modifier = Modifier.semantics { testTagsAsResourceId = true }.testTag("file_menu"),
    ) {
        DropdownMenuItem(
            text = { Text(stringResource(R.string.attach_open_with)) },
            leadingIcon = { Icon(MediaIcons.OpenExternal, null, modifier = Modifier.size(20.dp)) },
            onClick = {
                onDismiss()
                Shares.open(context, path)
            },
            modifier = Modifier.testTag("file_open"),
        )
        DropdownMenuItem(
            text = { Text(stringResource(R.string.attach_share)) },
            leadingIcon = { Icon(MediaIcons.Share, null, modifier = Modifier.size(20.dp)) },
            onClick = {
                onDismiss()
                Shares.share(context, path)
            },
            modifier = Modifier.testTag("file_share"),
        )
    }
}

private val ChipShape = RoundedCornerShape(14.dp)
