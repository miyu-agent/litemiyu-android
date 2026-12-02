package io.github.miyu_agent.litemiyu.ui.files

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.engine.Engine
import io.github.miyu_agent.litemiyu.engine.Folders
import io.github.miyu_agent.litemiyu.engine.newSession
import io.github.miyu_agent.litemiyu.platform.Platform
import io.github.miyu_agent.litemiyu.ui.LmIcons
import io.github.miyu_agent.litemiyu.ui.Navigator
import io.github.miyu_agent.litemiyu.ui.Page
import io.github.miyu_agent.litemiyu.ui.markdown.BodyStyle
import io.github.miyu_agent.litemiyu.ui.markdown.MonoStyle
import io.github.miyu_agent.litemiyu.ui.settings.Banner
import io.github.miyu_agent.litemiyu.ui.settings.Chevron
import io.github.miyu_agent.litemiyu.ui.settings.Hint
import io.github.miyu_agent.litemiyu.ui.settings.SectionLabel
import io.github.miyu_agent.litemiyu.ui.settings.SettingsPage
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 选新会话的工作目录（docs/02 第三节的 1「空会话」）：只列文件夹，从共享存储的根开始；能进、能回上一级、能新建；
 * 最上面是最近用过的几个目录（来自会话列表）。不用系统的文件夹选择器：它给的不是真实路径。
 * 「用这个文件夹」开一个在这里的新会话（只有空会话的页面能进来，说过话的会话不能换目录）。
 */
@Composable
fun FolderPage(engine: Engine, platform: Platform, nav: Navigator) {
    val c = LocalLm.current
    val granted by platform.files.granted.collectAsState()
    val sessions by engine.sessions.collectAsState()
    val open by engine.open.collectAsState()
    val root = remember { platform.files.sharedRoot() }
    var dir by rememberSaveable { mutableStateOf(root?.path ?: open.cwd) }
    var reload by remember { mutableIntStateOf(0) }
    var creating by rememberSaveable { mutableStateOf(false) }
    // 列出来的是哪个目录的（换了目录、还没列完时不显示旧的，也不闪「读不了」）。
    val listing by produceState<Pair<String, List<File>?>?>(null, dir, reload, granted) {
        val d = dir
        value = d to withContext(Dispatchers.IO) { Folders.list(File(d)) }
    }
    val recent by produceState(emptyList(), sessions) {
        value = withContext(Dispatchers.IO) { Folders.recent(sessions) }
    }
    val up = remember(dir) { Folders.up(File(dir), root) }

    SettingsPage(
        stringResource(R.string.folder_title),
        onBack = { nav.pop() },
        scroll = false,
        actions = {
            IconButton(onClick = { creating = true }, modifier = Modifier.testTag("new_folder")) {
                Icon(LmIcons.Plus, stringResource(R.string.new_folder), tint = c.text)
            }
        },
    ) {
        if (!granted) {
            Banner(stringResource(R.string.folder_no_access), warn = true)
            TextButton(onClick = { nav.push(Page.FileAccess) }, modifier = Modifier.padding(horizontal = 4.dp)) {
                Text(stringResource(R.string.files_grant_all))
            }
        }
        LazyColumn(Modifier.fillMaxWidth().weight(1f).testTag("folders")) {
            if (recent.isNotEmpty()) {
                item { SectionLabel(stringResource(R.string.folder_recent)) }
                items(recent) { path -> FolderRow(path, mono = true, tag = "recent") { dir = path } }
            }
            item { SectionLabel(stringResource(R.string.folder_current)) }
            item {
                Text(dir, color = c.text, style = MonoStyle, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp).testTag("folder_path"))
            }
            up?.let { parent ->
                item { FolderRow(stringResource(R.string.folder_up), detail = "..", tag = "folder_up") { dir = parent.path } }
            }
            val ready = listing?.takeIf { it.first == dir }
            val list = ready?.second
            when {
                ready == null -> Unit
                list == null -> item { Hint(stringResource(R.string.folder_unreadable)) }
                list.isEmpty() -> item { Hint(stringResource(R.string.folder_empty)) }
                else -> items(list, key = { it.path }) { f -> FolderRow(f.name, tag = "folder") { dir = f.path } }
            }
        }
        Row(
            horizontalArrangement = Arrangement.End,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            Button(
                onClick = {
                    engine.newSession(dir)
                    nav.pop()
                },
                modifier = Modifier.heightIn(min = 48.dp).testTag("use_folder"),
            ) { Text(stringResource(R.string.folder_use)) }
        }
    }

    if (creating) {
        NewFolderDialog(
            onDone = { name ->
                val made = File(dir, name)
                if (made.isDirectory || made.mkdir()) {
                    creating = false
                    reload++
                    dir = made.path
                    null
                } else {
                    R.string.folder_create_failed
                }
            },
            onDismiss = { creating = false },
        )
    }
}

/** 一行文件夹：名字（[mono] 时用等宽，整条路径），右边「›」。 */
@Composable
private fun FolderRow(name: String, detail: String? = null, mono: Boolean = false, tag: String, onClick: () -> Unit) {
    val c = LocalLm.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(onClick = onClick)
            .testTag(tag)
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Text(
            name,
            color = c.text,
            style = if (mono) MonoStyle else BodyStyle,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (detail != null) Text(detail, color = c.dim, style = BodyStyle, modifier = Modifier.padding(horizontal = 8.dp))
        Chevron()
    }
}

/** 新建文件夹：一个名字；[onDone] 交回 null 表示建好了，否则是没成的原因（字符串资源）。 */
@Composable
private fun NewFolderDialog(onDone: (String) -> Int?, onDismiss: () -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    var problem by remember { mutableStateOf<Int?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        // 对话框是另一个窗口：测试脚本照 resource-id 找按钮，这里也要打开。
        modifier = Modifier.semantics { testTagsAsResourceId = true },
        title = { Text(stringResource(R.string.new_folder)) },
        text = {
            OutlinedTextField(
                name,
                {
                    name = it
                    problem = null
                },
                label = { Text(stringResource(R.string.folder_name)) },
                singleLine = true,
                isError = problem != null,
                supportingText = problem?.let { p -> { Text(stringResource(p)) } },
                modifier = Modifier.testTag("folder_name"),
            )
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val trimmed = name.trim()
                    problem = when (Folders.nameProblem(trimmed)) {
                        Folders.NameProblem.EMPTY -> R.string.folder_name_empty
                        Folders.NameProblem.INVALID -> R.string.folder_name_invalid
                        Folders.NameProblem.TOO_LONG -> R.string.folder_name_too_long
                        null -> onDone(trimmed)
                    }
                },
                modifier = Modifier.testTag("folder_create"),
            ) { Text(stringResource(R.string.create)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
