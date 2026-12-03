package io.github.miyu_agent.litemiyu.ui.sheets

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.engine.ChatItem
import io.github.miyu_agent.litemiyu.engine.FileDiff
import io.github.miyu_agent.litemiyu.engine.Step
import io.github.miyu_agent.litemiyu.engine.StepLines
import io.github.miyu_agent.litemiyu.engine.StepStatus
import io.github.miyu_agent.litemiyu.engine.Subject
import io.github.miyu_agent.litemiyu.ui.LmIcons
import io.github.miyu_agent.litemiyu.ui.chat.DiffCard
import io.github.miyu_agent.litemiyu.ui.settings.DialogTags
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm

/**
 * 一个文件在这个会话里的全部改动（终端 `/files` 的整屏「文件修改」页、docs/zh/guide/interface.md「文件修改」：同一文件的几次改动接在
 * 一起）。每一次改动是时间线里那张差异卡片（[DiffCard]，同一套画法），从早到晚排；页面自己滚，卡片不限高。返回键、左上的箭头收起。
 */
@Composable
fun FileDiffPage(path: String, cwd: String, items: List<ChatItem>, onDismiss: () -> Unit) {
    val c = LocalLm.current
    val changes = changesOf(items, path)
    val shown = when (val r = StepLines.relative(path, cwd)) {
        Subject.WorkDir -> path
        is Subject.Text -> r.text
    }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        // 整屏的对话框是另一个窗口：状态栏、导航栏的图标照页面的明暗（浅色主题下原来是白的、看不清，h45 截图 s02）
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        val light = MaterialTheme.colorScheme.background.luminance() > 0.5f
        SideEffect {
            window?.let { w ->
                WindowCompat.getInsetsController(w, w.decorView).apply {
                    isAppearanceLightStatusBars = light
                    isAppearanceLightNavigationBars = light
                }
            }
        }
        Column(
            DialogTags
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .testTag("file_diff_page"),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(Modifier.widthIn(max = 720.dp).fillMaxSize()) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().height(56.dp)) {
                    IconButton(onClick = onDismiss, modifier = Modifier.testTag("back")) {
                        Icon(LmIcons.Back, stringResource(R.string.back), tint = c.text)
                    }
                    Column(Modifier.weight(1f).padding(end = 16.dp)) {
                        Text(stringResource(R.string.file_diff_title), color = c.dim, fontSize = 12.sp)
                        Text(shown, color = c.text, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
                    }
                }
                Column(
                    Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    for ((step, diff) in changes) DiffCard(diff, step, cwd, limitHeight = false)
                }
            }
        }
    }
}

/** 这个会话里改过 [path] 的每一次（做成了的写、改），从早到晚。 */
fun changesOf(items: List<ChatItem>, path: String): List<Pair<Step, FileDiff>> =
    items.filterIsInstance<ChatItem.Steps>().flatMap { it.steps }
        .filter { it.status == StepStatus.DONE }
        .flatMap { s -> s.diffs.filter { it.path == path }.map { s to it } }
