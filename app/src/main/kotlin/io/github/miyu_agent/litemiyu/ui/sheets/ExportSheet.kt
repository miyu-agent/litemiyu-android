package io.github.miyu_agent.litemiyu.ui.sheets

import io.github.miyu_agent.litemiyu.ui.WindowFit
import android.text.format.Formatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.engine.Engine
import io.github.miyu_agent.litemiyu.engine.Export
import io.github.miyu_agent.litemiyu.engine.exportMarkdown
import io.github.miyu_agent.litemiyu.media.ExportFiles
import io.github.miyu_agent.litemiyu.media.Shares
import io.github.miyu_agent.litemiyu.ui.settings.Pick
import io.github.miyu_agent.litemiyu.ui.settings.Segments
import io.github.miyu_agent.litemiyu.ui.chat.SmallStyle
import io.github.miyu_agent.litemiyu.ui.markdown.BodyStyle
import io.github.miyu_agent.litemiyu.ui.rememberCopier
import io.github.miyu_agent.litemiyu.ui.settings.DialogTags
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 导出会话（miyu-web 的导出框 `export-dialog.js` 里「仅导出对话为 Markdown 文件」那一种；终端 `/export` 只有这一种 Markdown，
 * LiteMiyu 没有存档包、给别的 agent 的那几种写法）：「带思考」「工具：一行、全文」，下面「复制」「分享」。导的时候按下的那一个转圈、
 * 都点不了；复制成了在框里写一句大小（miyu-web「已复制，…」），分享交给系统的分享面板（文件写在应用自己的缓存目录）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExportSheet(engine: Engine, sessionId: String, onDismiss: () -> Unit) {
    val c = LocalLm.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val copy = rememberCopier()
    var thinking by remember { mutableStateOf(true) }
    var fullTools by remember { mutableStateOf(false) }
    var working by remember { mutableStateOf<String?>(null) }
    var said by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
    val words = Export.Words(
        you = stringResource(R.string.export_you),
        reply = stringResource(R.string.export_reply),
        thought = stringResource(R.string.thought),
        failed = stringResource(R.string.export_failed_step),
        refused = stringResource(R.string.not_run, ""),
        report = stringResource(R.string.woke_report),
    )
    fun run(which: String, then: suspend (name: String, text: String) -> Unit) {
        if (working != null) return
        working = which
        said = null
        scope.launch {
            val done = engine.exportMarkdown(sessionId, Export.Options(thinking, fullTools), words)
            if (done == null) said = context.getString(R.string.export_failed, "—") to false else then(done.name, done.text)
            working = null
        }
    }
    ModalBottomSheet(contentWindowInsets = { WindowFit.sheetInsets }, onDismissRequest = onDismiss, modifier = DialogTags, sheetState = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded))) {
        // 矮窗口里面板放不下时自己能滚（页底「复制」「分享」够得着；docs/02 第二十八节第 8 条）
        Column(Modifier.verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 24.dp)) {
            Text(stringResource(R.string.export_title), color = c.accent, fontWeight = FontWeight.Bold, style = BodyStyle)
            Spacer(Modifier.size(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Text(stringResource(R.string.export_thinking), color = c.text, style = BodyStyle, modifier = Modifier.weight(1f))
                Switch(checked = thinking, onCheckedChange = { thinking = it }, modifier = Modifier.testTag("export_thinking"))
            }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Text(stringResource(R.string.export_tools), color = c.text, style = BodyStyle, modifier = Modifier.weight(1f))
                // 两样互斥、每样一两个字：分段按钮（docs/02 第四节「从几样里选」）
                Segments(
                    options = listOf(Pick(false, stringResource(R.string.export_tools_line)), Pick(true, stringResource(R.string.export_tools_full))),
                    selected = fullTools,
                    enabled = true,
                    tag = "export_tools",
                    modifier = Modifier.widthIn(max = 220.dp),
                ) { fullTools = it }
            }
            Spacer(Modifier.size(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(onClick = {
                    run("copy") { _, text ->
                        copy(text)
                        said = context.getString(R.string.export_copied, Formatter.formatShortFileSize(context, text.toByteArray().size.toLong())) to true
                    }
                }, enabled = working == null, modifier = Modifier.heightIn(min = 48.dp).testTag("export_copy")) {
                    if (working == "copy") Spinner()
                    Text(stringResource(R.string.export_copy))
                }
                Button(onClick = {
                    run("share") { name, text ->
                        val file = withContext(Dispatchers.IO) { ExportFiles.write(context, name, text) }
                        Shares.share(context, file.path, excludeSelf = true)
                        onDismiss()
                    }
                }, enabled = working == null, modifier = Modifier.heightIn(min = 48.dp).testTag("export_share")) {
                    if (working == "share") Spinner()
                    Text(stringResource(R.string.export_share))
                }
            }
            said?.let { (text, ok) ->
                Text(text, color = if (ok) c.good else c.error, style = SmallStyle, modifier = Modifier.padding(top = 8.dp).testTag("export_said"))
            }
        }
    }
}

@Composable
private fun Spinner() {
    CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(16.dp).padding(end = 0.dp))
    Spacer(Modifier.size(8.dp))
}
