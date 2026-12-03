package io.github.miyu_agent.litemiyu.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.acp.ModelFacts
import io.github.miyu_agent.litemiyu.ui.chat.SmallStyle
import io.github.miyu_agent.litemiyu.ui.markdown.BodyStyle
import io.github.miyu_agent.litemiyu.ui.markdown.MonoStyle
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm

// 模型资料页（[ModelPage]）、添加模型页（[AddModelPage]）共用的几样：一项一行（名字、值、来源、恢复），输入类型的一排勾选，
// 改一项的框。照终端的编辑窗（lm2-ui `ui/settings/model_popups.rs`）：自己写了的照写的画、右边写黄色的「自定义」；没写的暗着画
// 继承的值，右边暗着写它从哪来（核心给的 `sourceLabel`）；继承的也不知道的写「未知」。

/**
 * 一项：名字、现在的值；下面一行是来源（[own] 为真写「自定义」用警告色，否则暗着写 [source]）；核心说这一项不对的话（[error]）；
 * [own] 为真时右下「恢复默认」（[onReset]，界面先问一句）。[onEdit] 是 null 时点不了（这一项改不了）。
 */
@Composable
fun FacetRow(
    label: String,
    value: String,
    own: Boolean,
    source: String?,
    tag: String,
    enabled: Boolean,
    error: String?,
    onEdit: (() -> Unit)?,
    onReset: (() -> Unit)?,
    mono: Boolean = false,
) {
    val c = LocalLm.current
    Column(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .then(if (onEdit != null) Modifier.clickable(enabled = enabled, onClick = onEdit) else Modifier)
            .testTag("facet_$tag")
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, color = c.text, style = BodyStyle, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
            Text(
                value,
                color = if (own) c.text else c.dim,
                style = if (mono) MonoStyle else BodyStyle,
                fontWeight = if (own) FontWeight.Medium else null,
                textAlign = TextAlign.End,
                modifier = Modifier.padding(start = 12.dp).widthIn(max = 200.dp),
            )
        }
        SourceAndReset(own, source, tag, enabled, onReset.takeIf { own })
        if (error != null) Text(error, color = c.error, style = SmallStyle, modifier = Modifier.padding(top = 2.dp).testTag("facet_error_$tag"))
    }
}

/** 来源（左）和「恢复默认」（右，自己写了的才有）放一行：不另占一行的高度。 */
@Composable
private fun SourceAndReset(own: Boolean, source: String?, tag: String, enabled: Boolean, onReset: (() -> Unit)?) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().heightIn(min = 20.dp)) {
        Column(Modifier.weight(1f)) { SourceLine(own, source) }
        if (onReset != null) {
            TextButton(onClick = onReset, enabled = enabled, modifier = Modifier.heightIn(min = 40.dp).testTag("reset_$tag")) {
                Text(stringResource(R.string.reset_default), style = SmallStyle)
            }
        }
    }
}

/** 输入类型那一排勾选下面：来源、核心说不对的话、「恢复默认」（同 [FacetRow] 的下半截）。 */
@Composable
fun FacetFoot(own: Boolean, source: String?, tag: String, enabled: Boolean, error: String?, onReset: () -> Unit) {
    val c = LocalLm.current
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
        SourceAndReset(own, source, tag, enabled, onReset.takeIf { own })
        if (error != null) Text(error, color = c.error, style = SmallStyle, modifier = Modifier.padding(top = 2.dp).testTag("facet_error_$tag"))
    }
}

/** 来源那一行：自己写了的黄色「自定义」（终端 `source()`），继承的暗着写从哪来；都没有的不画。 */
@Composable
private fun SourceLine(own: Boolean, source: String?) {
    val c = LocalLm.current
    when {
        own -> Text(stringResource(R.string.source_own), color = c.warn, style = SmallStyle)
        !source.isNullOrEmpty() -> Text(source, color = c.dim, style = SmallStyle)
    }
}

/**
 * 输入类型：五个能勾的小块（终端编辑窗里一排 `[x] 文字`）。[on] 是现在勾着的（没写的照继承的、暗着画：[own] 为假），点一个
 * 交回点完以后勾着的（先后照 [ModelFacts.INPUTS]）。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun InputChips(on: List<String>, own: Boolean, enabled: Boolean, onChange: (List<String>) -> Unit) {
    val c = LocalLm.current
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(horizontal = 16.dp)) {
        for (kind in ModelFacts.INPUTS) {
            val ticked = kind in on
            FilterChip(
                selected = ticked,
                onClick = {
                    val next = if (ticked) on - kind else on + kind
                    onChange(ModelFacts.INPUTS.filter { it in next })
                },
                enabled = enabled,
                label = { Text(inputName(kind), color = if (own || !ticked) c.text else c.dim) },
                modifier = Modifier.testTag("input_$kind"),
            )
        }
    }
}

/** 一种输入类型的说法（终端 `models.options`）。认不得的照原样。 */
@Composable
fun inputName(kind: String): String = when (kind) {
    "text" -> stringResource(R.string.input_text)
    "image" -> stringResource(R.string.input_image)
    "pdf" -> stringResource(R.string.input_pdf)
    "audio" -> stringResource(R.string.input_audio)
    "video" -> stringResource(R.string.input_video)
    else -> kind
}

/**
 * 改一项数（上下文窗口、最大输出、温度）的框：原来写了的填好、光标在末尾。填的字原样交给核心（`128k`、`1m` 也收），对不对
 * 由核心说。清空了交空字（恢复成继承的，同终端把一项清空）。[placeholder] 是空着时暗着写的（继承的值）。
 */
@Composable
fun NumberDialog(title: String, initial: String, placeholder: String?, decimal: Boolean, onDone: (String) -> Unit, onDismiss: () -> Unit) {
    val field = rememberTextFieldState(initial, TextRange(initial.length))
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = DialogTags,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                state = field,
                lineLimits = TextFieldLineLimits.SingleLine,
                textStyle = MonoStyle,
                placeholder = placeholder?.let { { Text(it) } },
                // 窗口要能写 128k、1m：用普通的键盘；温度只要数
                keyboardOptions = KeyboardOptions(keyboardType = if (decimal) KeyboardType.Decimal else KeyboardType.Ascii, autoCorrectEnabled = false),
                modifier = Modifier.fillMaxWidth().focusRequester(focus).testTag("edit_value"),
            )
        },
        confirmButton = {
            TextButton(onClick = { onDone(field.text.toString().trim()) }, modifier = Modifier.testTag("edit_ok")) { Text(stringResource(R.string.ok)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/** 思考程度：「继承默认设置」（交 null）和这个模型的几档（终端编辑窗的选项）。 */
@Composable
fun EffortDialog(levels: List<String>, current: String?, onDone: (String?) -> Unit, onDismiss: () -> Unit) {
    val c = LocalLm.current
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = DialogTags,
        title = { Text(stringResource(R.string.field_effort)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                for (level in listOf<String?>(null) + levels) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clickable { onDone(level) }
                            .testTag("effort_${level ?: "inherit"}"),
                    ) {
                        RadioButton(selected = level == current, onClick = { onDone(level) })
                        Text(level ?: stringResource(R.string.effort_inherit), color = c.text, style = BodyStyle)
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/** 温度的数怎么写：整数不带小数点，别的照原样（0.7）。 */
fun temperatureText(t: Double): String = if (t == Math.rint(t) && kotlin.math.abs(t) < 1e9) t.toLong().toString() else t.toString()
