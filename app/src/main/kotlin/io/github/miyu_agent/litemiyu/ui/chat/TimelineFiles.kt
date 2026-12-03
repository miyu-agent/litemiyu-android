package io.github.miyu_agent.litemiyu.ui.chat

import androidx.compose.foundation.clickable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.engine.Step
import io.github.miyu_agent.litemiyu.engine.StepKind
import io.github.miyu_agent.litemiyu.ui.markdown.FILE_LINK
import java.io.File

/**
 * 读、写、编辑的那一步指着的文件，还在的话是它的绝对路径（点那一行的路径出「用其他应用打开」「分享」）；别的步、文件不在了是 null。
 * 一步的路径、状态变了才再看一眼文件在不在。
 */
@Composable
fun rememberOpenableFile(step: Step): String? {
    val path = step.path
    return remember(path, step.status, step.kind) {
        path?.takeIf { (step.kind == StepKind.READ || step.kind == StepKind.EDIT) && it.startsWith("/") && File(it).isFile }
    }
}

/**
 * 路径那一格能点：点了交给对话页的 UriHandler（`file://` 的本机文件出 [io.github.miyu_agent.litemiyu.ui.media.FileActions]），
 * 下面一条细虚线（同正文里行内代码写的文件路径）。点它不展开这一步（自己的点击先拿走）。
 */
fun Modifier.fileLink(path: String, color: Color): Modifier = composed {
    val uri = LocalUriHandler.current
    val label = stringResource(R.string.attach_open_with)
    this
        .drawBehind {
            val y = size.height - 1.dp.toPx()
            drawLine(
                color.copy(alpha = 0.7f),
                Offset(0f, y),
                Offset(size.width, y),
                1.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 2.dp.toPx())),
            )
        }
        .clickable(onClickLabel = label, role = Role.Button) { uri.openUri(FILE_LINK + path) }
}
