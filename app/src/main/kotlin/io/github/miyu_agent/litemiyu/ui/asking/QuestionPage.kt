package io.github.miyu_agent.litemiyu.ui.asking

import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.unit.dp
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.engine.AskFlow
import io.github.miyu_agent.litemiyu.engine.AskQuestion
import io.github.miyu_agent.litemiyu.engine.AskState
import io.github.miyu_agent.litemiyu.ui.WindowFit
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm

/**
 * 一道题（miyu-web `questionPage`）：问题（粗，[QuestionHead] 钉在上面）、选项一行一个（编号、标题、推荐的标记、暗色的说明、有文字画的下面一块等宽字）、
 * 最后一项「输入其他答案」、下面「添加补充」。没有选项的题直接是一个框（点了才弹键盘）。
 */
@Composable
internal fun QuestionPage(
    q: AskQuestion,
    s: AskState,
    drafts: Map<String, String>,
    editing: Edit?,
    freeText: Boolean,
    act: AskActions,
    compact: Boolean = false,
    trailing: (@Composable () -> Unit)? = null,
) {
    val c = LocalLm.current
    val t = s.tab
    if (freeText) {
        Box(Modifier.padding(horizontal = 8.dp)) {
            EditBox("o$t", drafts["o$t"] ?: s.custom[t], stringResource(R.string.ask_edit_hint), "ask_free", focusNow = false, onChange = { act.draft("o$t", it) }, onDone = act.saveOther, trailing = trailing.takeIf { compact })
        }
        if (!compact) Spacer(Modifier.size(4.dp))
        return
    }
    // 矮窗口里正在写「输入其他答案」、补充时（[compact]）：抽屉里别的都让，只留那一格和保存（docs/02 第二十八节第 3 条）
    if (compact) {
        val hint = stringResource(if (editing == Edit.OTHER) R.string.ask_edit_hint else R.string.ask_notes_hint)
        val key = if (editing == Edit.OTHER) "o$t" else "n$t"
        val shown = drafts[key] ?: if (editing == Edit.OTHER) s.custom[t] else s.notes[t]
        val tag = if (editing == Edit.OTHER) "ask_other_field" else "ask_note_field"
        Box(Modifier.padding(horizontal = 8.dp)) {
            EditBox(key, shown, hint, tag, focusNow = true, onChange = { act.draft(key, it) }, onDone = if (editing == Edit.OTHER) act.saveOther else act.saveNote, trailing = trailing)
        }
        return
    }
    val recommended = stringResource(R.string.ask_recommended)
    q.options.forEachIndexed { i, o ->
        val picked = if (q.multiple) i in s.checked[t] else s.choice[t] == i
        OptionRow(
            tag = "ask_option_$i",
            selected = picked && !q.multiple,
            onClick = { act.pick(i) },
            mark = { if (q.multiple) CheckBox(picked) else NumBox(i + 1, picked) },
        ) {
            OptionLabel(o.shown, recommended.takeIf { o.recommended })
            o.description?.let { Text(it, style = AskLook.Desc, color = c.dim, modifier = Modifier.padding(top = 2.dp)) }
            o.preview?.let {
                Spacer(Modifier.size(6.dp))
                CodeBlock(it, c.dim, 140, "ask_preview_$i")
            }
        }
    }
    // 最后一项「输入其他答案」：点了那一行变成框（这时才弹键盘）；保存了的写「自定义：打的字」。
    val saved = s.custom[t]
    val chosen = saved.isNotBlank() && !q.multiple
    OptionRow(
        tag = "ask_other",
        selected = chosen,
        onClick = if (editing == Edit.OTHER) null else ({ act.edit(Edit.OTHER) }),
        mark = { if (q.multiple) CheckBox(saved.isNotBlank()) else NumBox(q.options.size + 1, chosen) },
    ) {
        if (editing == Edit.OTHER) {
            EditBox("o$t", drafts["o$t"] ?: saved, stringResource(R.string.ask_edit_hint), "ask_other_field", focusNow = true, onChange = { act.draft("o$t", it) }, onDone = act.saveOther)
        } else {
            Text(
                if (saved.isNotBlank()) stringResource(R.string.ask_custom, saved) else stringResource(R.string.ask_other),
                style = AskLook.Label,
                color = if (saved.isNotBlank()) c.text else c.dim,
            )
        }
    }
    NotesRow(s, drafts, editing, act)
}

/** 补充（终端的 `n`，miyu-web 选项下面的「添加补充」）：没写的一个暗色的小按钮；写了的一行「补充  打的字」，点了接着改；写的时候是一个框。 */
@Composable
private fun NotesRow(s: AskState, drafts: Map<String, String>, editing: Edit?, act: AskActions) {
    val c = LocalLm.current
    val t = s.tab
    val label = stringResource(R.string.ask_notes_label)
    when {
        editing == Edit.NOTE -> Row(verticalAlignment = Alignment.Top, modifier = Modifier.padding(start = 8.dp, top = 6.dp)) {
            Text(label, style = AskLook.Small, color = c.faint, modifier = Modifier.padding(top = 10.dp))
            Spacer(Modifier.width(10.dp))
            EditBox("n$t", drafts["n$t"] ?: s.notes[t], stringResource(R.string.ask_notes_hint), "ask_note_field", focusNow = true, onChange = { act.draft("n$t", it) }, onDone = act.saveNote)
        }
        s.notes[t].isNotBlank() -> Row(
            verticalAlignment = Alignment.Top,
            modifier = Modifier
                .fillMaxWidth()
                .clickable(role = Role.Button) { act.edit(Edit.NOTE) }
                .heightIn(min = 44.dp)
                .padding(horizontal = 8.dp, vertical = 11.dp)
                .testTag("ask_note"),
        ) {
            Text(label, style = AskLook.Small, color = c.faint)
            Spacer(Modifier.width(10.dp))
            Text(s.notes[t], style = AskLook.Small, color = c.text)
        }
        else -> Box(
            contentAlignment = Alignment.CenterStart,
            modifier = Modifier
                .heightIn(min = 44.dp)
                .clickable(role = Role.Button) { act.edit(Edit.NOTE) }
                .padding(horizontal = 8.dp)
                .testTag("ask_note_add"),
        ) {
            Text(stringResource(R.string.ask_notes_add), style = AskLook.Small, color = c.faint)
        }
    }
}

/**
 * 问题（粗）：钉在抽屉上面，选项在下面滚（终端放不下时钉着问题）。问题本身最高 [QUESTION_LINES] 行，再长的在这一块里自己滚。
 */
@Composable
internal fun QuestionHead(text: String) {
    val c = LocalLm.current
    // 照这种字量出几行有多高（字体放大时 sp 换 dp 不一定是线性的，不自己乘）。矮窗口里钉着最多两行（抽屉只有一百多 dp，docs/02 第二十八节第 2 条）
    val measurer = rememberTextMeasurer()
    val n = if (WindowFit.short()) QUESTION_LINES_SHORT else QUESTION_LINES
    val lines = remember(measurer, n) { List(n) { "国" }.joinToString("\n") }
    val max = with(LocalDensity.current) { measurer.measure(lines, AskLook.Question).size.height.toDp() }
    val scroll = rememberScrollState()
    val veil = MaterialTheme.colorScheme.surfaceContainerHigh
    val brush = remember(veil) { Brush.verticalGradient(listOf(veil.copy(alpha = 0f), veil)) }
    Box(
        Modifier
            .padding(start = 8.dp, end = 8.dp, bottom = if (WindowFit.short()) 4.dp else 8.dp)
            .heightIn(max = max)
            .testTag("ask_question"),
    ) {
        Box(Modifier.fillMaxWidth().verticalScroll(scroll)) { Text(text, style = AskLook.Question, color = c.text) }
        // 下面还有没读到的：下沿淡出一小截，提示这一块能往下滚
        if (scroll.canScrollForward) Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(14.dp).background(brush))
    }
}

/** 问题钉在上面时最高几行（再长在这一块里滚）。 */
private const val QUESTION_LINES = 4

/** 矮窗口里键盘开着、问题钉在上面时最高几行。 */
private const val QUESTION_LINES_SHORT = 2

/** 「确认」页（两道题及以上）：一道一行「短名：回答」，没答的红色「未回答」；「提交」在右下角（没答的那道交空的）。 */
@Composable
internal fun ReviewPage(qs: List<AskQuestion>, s: AskState, sep: String) {
    val c = LocalLm.current
    val colon = stringResource(R.string.ask_label_sep)
    val missing = stringResource(R.string.ask_unanswered)
    Column(Modifier.padding(horizontal = 8.dp).testTag("ask_review")) {
        qs.forEachIndexed { i, q ->
            val got = AskFlow.answerOf(qs, s, i, sep)
            Text(
                buildAnnotatedString {
                    withStyle(SpanStyle(fontWeight = FontWeight.SemiBold, color = c.text)) { append(q.label + colon) }
                    withStyle(SpanStyle(color = if (got == null) c.error else c.dim)) { append(got ?: missing) }
                },
                style = AskLook.Label.copy(fontWeight = FontWeight.Normal),
                modifier = Modifier.padding(vertical = 4.dp).testTag("ask_review_$i"),
            )
            if (s.notes[i].isNotBlank()) {
                Text(stringResource(R.string.ask_notes_line, s.notes[i]), style = AskLook.Desc, color = c.dim, modifier = Modifier.padding(bottom = 2.dp))
            }
        }
    }
}

/**
 * 写字的框（「输入其他答案」、补充、没有选项的题）：跟着字长高，键盘右下是「完成」，按了等于「保存」。[key] 认是哪一道的哪一样
 * （换题时换一个框）；[focusNow] 为真的一出来就要焦点、弹键盘（点了「输入其他答案」那一行），没有选项的题的框点了才弹。
 */
@Composable
internal fun EditBox(
    key: String,
    value: String,
    hint: String,
    tag: String,
    focusNow: Boolean,
    onChange: (String) -> Unit,
    onDone: () -> Unit,
    trailing: (@Composable () -> Unit)? = null,
) {
    val c = LocalLm.current
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val state = remember(key) { TextFieldState(value) }
    LaunchedEffect(state) { snapshotFlow { state.text.toString() }.collect { onChange(it) } }
    // 键盘弹出来、抽屉变矮以后，正在写的这个框整个露出来（只在获得焦点时滚到它那里，框被挤到抽屉下沿外面）
    val bring = remember { BringIntoViewRequester() }
    var focused by remember { mutableStateOf(false) }
    val ime = WindowInsets.ime.getBottom(LocalDensity.current)
    LaunchedEffect(focused, ime) { if (focused) bring.bringIntoView() }
    if (focusNow) {
        LaunchedEffect(key) {
            focus.requestFocus()
            keyboard?.show()
        }
    }
    // 保存的按钮在矮窗口里放在框的右端（[trailing]，框、按钮一排，抽屉只有一排的高）；平常没有
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 44.dp)
            .bringIntoViewRequester(bring)
            .background(MaterialTheme.colorScheme.surfaceContainerHighest, RoundedCornerShape(10.dp)),
    ) {
        Box(
            contentAlignment = Alignment.CenterStart,
            modifier = Modifier
                .weight(1f)
                .padding(start = 12.dp, end = if (trailing == null) 12.dp else 4.dp, top = 10.dp, bottom = 10.dp),
        ) {
            BasicTextField(
                state = state,
                textStyle = AskLook.Label.copy(color = c.text, fontWeight = FontWeight.Normal),
                cursorBrush = SolidColor(c.accent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                onKeyboardAction = { onDone() },
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(focus)
                    .onFocusChanged { focused = it.isFocused }
                    .testTag(tag),
            )
            if (state.text.isEmpty()) Text(hint, style = AskLook.Label.copy(fontWeight = FontWeight.Normal), color = c.faint)
        }
        trailing?.invoke()
    }
}
