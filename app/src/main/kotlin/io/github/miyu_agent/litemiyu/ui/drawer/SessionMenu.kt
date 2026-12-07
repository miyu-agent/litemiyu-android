package io.github.miyu_agent.litemiyu.ui.drawer

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.selectAll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.window.PopupProperties
import io.github.miyu_agent.litemiyu.ui.flash.Flash
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.engine.Engine
import io.github.miyu_agent.litemiyu.engine.RenameNote
import io.github.miyu_agent.litemiyu.engine.Retitle
import io.github.miyu_agent.litemiyu.ui.settings.AskDialog
import io.github.miyu_agent.litemiyu.ui.settings.DialogTags
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm

/**
 * 长按一个会话出的菜单（照 miyu-web 左栏会话的菜单 `sidebar.js`：复制会话编号、重命名、导出…、删除，删除是红的）。最上面多一项
 * 「选择」（[onSelect]）：进多选并且勾上这一个（miyu-web 是「会话」那一行右边悬停才露的按钮进多选，触屏上长按是选择的常规入口）。
 * 核心不能改名的（旧的核心）不列「重命名」；没给导出的（[onExport] 是 null）不列「导出…」。点「删除」照原来的样子让那一行
 * 变成「再点一次删除」（[onDelete]）。
 */
@Composable
fun SessionMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    onSelect: () -> Unit,
    onCopyId: () -> Unit,
    onRename: (() -> Unit)?,
    onExport: (() -> Unit)?,
    onDelete: () -> Unit,
) {
    val c = LocalLm.current
    // 点抽屉外面一下连抽屉一起关（同换模型面板里的小菜单）：菜单不抢焦点，外面那一下落到抽屉的遮罩上；点抽屉里别处照样收起菜单。
    // 返回键先收菜单。
    BackHandler(expanded) { onDismiss() }
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        properties = PopupProperties(focusable = false),
        modifier = DialogTags.testTag("session_menu"),
    ) {
        DropdownMenuItem(text = { Text(stringResource(R.string.drawer_select)) }, onClick = { onDismiss(); onSelect() }, modifier = Modifier.testTag("menu_select"))
        DropdownMenuItem(text = { Text(stringResource(R.string.copy_session_id)) }, onClick = { onDismiss(); onCopyId() }, modifier = Modifier.testTag("menu_copy_id"))
        if (onRename != null) {
            DropdownMenuItem(text = { Text(stringResource(R.string.rename)) }, onClick = { onDismiss(); onRename() }, modifier = Modifier.testTag("menu_rename"))
        }
        if (onExport != null) {
            DropdownMenuItem(text = { Text(stringResource(R.string.export_menu)) }, onClick = { onDismiss(); onExport() }, modifier = Modifier.testTag("menu_export"))
        }
        DropdownMenuItem(
            text = { Text(stringResource(R.string.session_delete), color = c.error) },
            onClick = { onDismiss(); onDelete() },
            modifier = Modifier.testTag("menu_delete"),
        )
    }
}

/**
 * 改名的框（终端 `/rename` 的三种：写一个名字、清空了是去掉、「重新生成标题」让 AI 起；miyu-web 左栏改名是把标题换成输入框、
 * 原来的标题填好全选）。[current] 是人起的或者核心照第一句话写的标题（没有的是 null）；[canRetitle]：会话说过话才有可起的。
 * 清空了、原来有标题的，先问一句再去掉（去掉以后列表里写第一句话）。
 */
@Composable
fun RenameDialog(current: String?, canRetitle: Boolean, onDone: (Retitle) -> Unit, onDismiss: () -> Unit) {
    val field = rememberTextFieldState(current.orEmpty())
    val focus = remember { FocusRequester() }
    var asking by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        field.edit { selectAll() }
        focus.requestFocus()
    }
    fun submit() {
        val t = field.text.toString().trim()
        when {
            t.isNotEmpty() -> onDone(Retitle.To(t))
            current != null -> asking = true
            else -> onDismiss()
        }
    }
    if (asking) {
        AskDialog(
            title = stringResource(R.string.rename_clear_ask),
            text = stringResource(R.string.rename_clear_text),
            confirm = stringResource(R.string.rename_clear),
            onConfirm = { onDone(Retitle.Clear) },
            onDismiss = { asking = false },
        )
        return
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = DialogTags,
        title = { Text(stringResource(R.string.rename)) },
        text = {
            Column {
                OutlinedTextField(
                    state = field,
                    lineLimits = TextFieldLineLimits.SingleLine,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    onKeyboardAction = { submit() },
                    modifier = Modifier.fillMaxWidth().focusRequester(focus).testTag("rename_input"),
                )
                if (canRetitle) {
                    TextButton(onClick = { onDone(Retitle.Ai) }, modifier = Modifier.testTag("rename_ai")) {
                        Text(stringResource(R.string.rename_retitle))
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { submit() }, modifier = Modifier.testTag("rename_ok")) { Text(stringResource(R.string.ok)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/** 改名的结果提示一句（顶上出来的提示，[io.github.miyu_agent.litemiyu.ui.flash.Flash]）：字照终端 `rename.*`，没成的照核心的原话。 */
@Composable
fun RenameFlashes(engine: Engine) {
    val context = LocalContext.current
    LaunchedEffect(engine) {
        engine.renameNotes.collect { n ->
            val text = when (n) {
                is RenameNote.Done -> n.title?.let { context.getString(R.string.rename_done, it) } ?: context.getString(R.string.rename_removed)
                is RenameNote.Queued -> context.getString(R.string.rename_queued)
                is RenameNote.Working -> context.getString(R.string.rename_retitling)
                is RenameNote.Failed -> n.message.takeIf { it.isNotBlank() } ?: return@collect
            }
            Flash.show(context, text)
        }
    }
}
