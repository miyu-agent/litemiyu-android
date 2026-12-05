package io.github.miyu_agent.litemiyu.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.acp.NewProvider
import io.github.miyu_agent.litemiyu.ui.markdown.MonoStyle

/** 接口的三种（约定里 `driver` 的值）和它们的说法（照终端「开头」的 drivers）。 */
val Drivers = listOf(
    "openai-chat" to R.string.driver_openai_chat,
    "anthropic" to R.string.driver_anthropic,
    "openai-responses" to R.string.driver_openai_responses,
)

/**
 * 表单的主要按钮画在页面别处（首次引导页底那一排的右端）时，表单把「交」的动作交给它：页底的按钮点了调 [action]。
 */
class FormSubmit {
    var action: (() -> Unit)? = null
}

/**
 * 添加供应商的第二步（设置里、首次引导里共用）：选了目录里的一家只填密钥；自定义的填地址、接口、密钥，显示名称和编号可以不填
 * （不填由核心起）。填得对不对由核心判断（`bad_url`、`id_taken` 之类，[error] 是核心给人看的话）。
 * 密钥的字在 [rememberKeyState] 里，离开这一页时清掉。[bar] 不是 null 时主要的按钮在页底（首次引导），表单里不画；在连的时候表单里
 * 写「正在连接…」和「取消」（停下这一次，留在这一页）。
 */
@Composable
fun ProviderForm(
    choice: NewChoice,
    busy: Boolean,
    enabled: Boolean,
    submitLabel: String,
    error: String?,
    onSubmit: (NewProvider) -> Unit,
    onCancel: () -> Unit = {},
    bar: FormSubmit? = null,
) {
    val key = rememberKeyState()
    Column(Modifier.fillMaxWidth()) {
        when (choice) {
            is NewChoice.FromCatalog -> {
                SectionLabel(choice.vendor.name)
                Hint(stringResource(R.string.key_sub, choice.vendor.name))
                KeyField(key, enabled = enabled && !busy, saved = false)
                FormError(error)
                Submit(submitLabel, busy, enabled, onCancel, bar) {
                    onSubmit(NewProvider.FromCatalog(choice.vendor.id, key.secretOrNull()))
                }
            }
            NewChoice.Custom -> CustomFields(key, busy, enabled, submitLabel, error, onSubmit, onCancel, bar)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CustomFields(
    key: androidx.compose.foundation.text.input.TextFieldState,
    busy: Boolean,
    enabled: Boolean,
    submitLabel: String,
    error: String?,
    onSubmit: (NewProvider) -> Unit,
    onCancel: () -> Unit,
    bar: FormSubmit?,
) {
    var url by rememberSaveable { mutableStateOf("") }
    var driver by rememberSaveable { mutableStateOf(Drivers.first().first) }
    var name by rememberSaveable { mutableStateOf("") }
    var id by rememberSaveable { mutableStateOf("") }
    val can = enabled && !busy
    SectionLabel(stringResource(R.string.custom_title))
    Hint(stringResource(R.string.custom_sub))
    Field(url, { url = it }, R.string.field_url, "custom_url", can, hint = "https://…", keyboard = KeyboardType.Uri, mono = true)
    Hint(stringResource(R.string.field_driver))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(horizontal = 16.dp)) {
        for ((wire, label) in Drivers) {
            FilterChip(
                selected = driver == wire,
                onClick = { driver = wire },
                enabled = can,
                label = { Text(stringResource(label)) },
                modifier = Modifier.heightIn(min = 48.dp).testTag("driver_$wire"),
            )
        }
    }
    KeyField(key, enabled = can, saved = false)
    Field(name, { name = it }, R.string.field_name, "custom_name", can, hint = stringResource(R.string.field_name_hint))
    Field(id, { id = it }, R.string.field_id, "custom_id", can, hint = stringResource(R.string.field_id_hint), mono = true)
    FormError(error)
    Submit(submitLabel, busy, enabled, onCancel, bar) {
        onSubmit(
            NewProvider.Custom(
                baseUrl = url.trim(),
                id = id.trim().ifEmpty { null },
                name = name.trim().ifEmpty { null },
                driver = driver,
                key = key.secretOrNull(),
            ),
        )
    }
}

/** 一格单行的字。 */
@Composable
fun Field(
    value: String,
    onChange: (String) -> Unit,
    label: Int,
    tag: String,
    enabled: Boolean,
    hint: String? = null,
    keyboard: KeyboardType = KeyboardType.Text,
    mono: Boolean = false,
) {
    OutlinedTextField(
        value,
        onChange,
        enabled = enabled,
        singleLine = true,
        label = { Text(stringResource(label)) },
        placeholder = hint?.let { { Text(it) } },
        textStyle = if (mono) MonoStyle else androidx.compose.material3.LocalTextStyle.current,
        keyboardOptions = KeyboardOptions(keyboardType = keyboard, autoCorrectEnabled = false),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).testTag(tag),
    )
}

@Composable
private fun FormError(error: String?) {
    if (!error.isNullOrEmpty()) Outcome(error, ok = false)
}

/**
 * 表单的主要按钮：[bar] 是 null 时画在表单最后、靠右，在连的时候「取消」在它左边（docs/02 第四节：次要的在主要的左边）；
 * [bar] 不是 null 时按钮在页底，这里只把动作交过去，在连的时候写一行「正在连接…」和「取消」。
 */
@Composable
private fun Submit(label: String, busy: Boolean, enabled: Boolean, onCancel: () -> Unit, bar: FormSubmit?, onClick: () -> Unit) {
    if (bar != null) {
        SideEffect { bar.action = onClick }
        if (busy) {
            Row(Modifier.fillMaxWidth().padding(end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Working(stringResource(R.string.testing), Modifier.weight(1f))
                // 在连的时候能停下（核心的超时以前不用干等）；写进去了的不撤回
                CancelButton(onCancel)
            }
        }
        return
    }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 在连的时候能停下（核心的超时以前不用干等）；写进去了的不撤回
        if (busy) CancelButton(onCancel)
        BusyButton(label, busy = busy, enabled = enabled, tag = "submit", onClick = onClick)
    }
}
