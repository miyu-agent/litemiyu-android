package io.github.miyu_agent.litemiyu.ui.settings

import io.github.miyu_agent.litemiyu.ui.Haptics
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.acp.SettingItem
import io.github.miyu_agent.litemiyu.acp.SettingKind
import io.github.miyu_agent.litemiyu.platform.AppLanguage
import androidx.compose.ui.platform.LocalContext
import io.github.miyu_agent.litemiyu.engine.Op
import io.github.miyu_agent.litemiyu.engine.SettingsHub
import io.github.miyu_agent.litemiyu.engine.SettingsState
import io.github.miyu_agent.litemiyu.ui.Navigator
import io.github.miyu_agent.litemiyu.ui.chat.SmallStyle
import io.github.miyu_agent.litemiyu.ui.markdown.BodyStyle
import io.github.miyu_agent.litemiyu.ui.markdown.MonoStyle
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm

/**
 * 「通用」：`settings/list` 给什么画什么。按 `group` 分组（组的先后照各组第一次出现的次序，核心给的条目不保证按组排在一起），
 * 组名用 `groupLabel`；名字、说明、选项的说法都用核心给的。`bool` 是开关，别的点了弹一个改的框（[SettingEditor]）。
 * 改了就 `settings/set`；核心拒绝的在这一项下面显示核心的话。不是默认值的项右边有「恢复默认」。
 */
@Composable
fun GeneralPage(state: SettingsState, hub: SettingsHub, nav: Navigator) {
    LaunchedEffect(state.supported) { if (state.supported == true) hub.loadItems() }
    DisposableEffect(Unit) { onDispose { hub.clearNote() } }
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    SettingsPage(stringResource(R.string.menu_general), onBack = { nav.pop() }) {
        SettingsGate(state) { readOnly ->
            val items = state.items ?: return@SettingsGate Working(stringResource(R.string.loading))
            // 「界面语言」同时管应用自己的字（功能对照第 20 项）：人在这里改了就照它换。只在改的时候换，打开这一页不动
            // （人可能在系统设置的「应用语言」里另选过，核心是「跟随系统」时两边本来就一致：起核心时的 LANG 照应用的语言）
            val context = LocalContext.current
            fun set(key: String, value: Any?) {
                hub.set(key, value)
                if (key == LANGUAGE) AppLanguage.apply(context, value)
            }
            val enabled = !readOnly && state.busy == null
            for ((_, group) in items.groupBy { it.group }) {
                SectionLabel(group.first().groupLabel ?: group.first().group.orEmpty())
                for (item in group) {
                    SettingRow(
                        item,
                        rejected = state.rejected[item.key],
                        busy = state.busy?.op == Op.SETTING && state.busy.target == item.key,
                        enabled = enabled,
                        onEdit = { editing = item.key },
                        onSet = { set(item.key, it) },
                        menuOpen = editing == item.key,
                        onMenuDismiss = { editing = null },
                    )
                }
            }
            val item = items.firstOrNull { it.key == editing }
            // 单选的在那一行贴着值弹菜单（[SettingRow]），别的弹改的框
            if (item != null && item.kind != SettingKind.CHOICE) {
                SettingEditor(item, onDone = { value ->
                    editing = null
                    set(item.key, value)
                }, onDismiss = { editing = null })
            }
        }
    }
}

/** 一项：名字、现在的值（开关就是开关）、说明；核心拒绝时的话；「恢复默认」。预设页上「默认预设」那一项也用它（[PresetsPage]）。 */
@Composable
internal fun SettingRow(
    item: SettingItem,
    rejected: String?,
    busy: Boolean,
    enabled: Boolean,
    onEdit: () -> Unit,
    onSet: (Any?) -> Unit,
    menuOpen: Boolean,
    onMenuDismiss: () -> Unit,
) {
    val c = LocalLm.current
    val bool = item.kind == SettingKind.BOOL
    val choice = item.kind == SettingKind.CHOICE
    Column(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(enabled = enabled, role = if (choice) Role.DropdownList else null) { if (bool) onSet(item.value != true) else onEdit() }
            .testTag("setting_${item.key}")
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        val haptics = Haptics.current()
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(item.label, color = c.text, style = BodyStyle, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
            if (bool) {
                Switch(
                    checked = item.value == true,
                    onCheckedChange = { haptics.toggle(it); onSet(it) },
                    enabled = enabled,
                    modifier = Modifier.testTag("switch_${item.key}"),
                )
            } else {
                // 单选的：值后面朝下的箭头，点了贴着值弹菜单、现在的那一项打勾（docs/02 第四节「从几样里选」；miyu-web 设置的 `select()`）
                Box {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            valueText(item),
                            color = if (item.value == null) c.dim else c.text,
                            style = if (item.kind == SettingKind.INT || item.kind == SettingKind.DURATION) MonoStyle else BodyStyle,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(start = 12.dp).widthIn(max = 180.dp),
                        )
                        if (choice) DropArrow(enabled)
                    }
                    if (choice) {
                        ChoiceMenu(
                            expanded = menuOpen,
                            options = item.choices.map { Pick(it.value, it.label) },
                            selected = item.value?.toString(),
                            tag = "choice_${item.key}",
                            onDismiss = onMenuDismiss,
                        ) { onMenuDismiss(); onSet(it) }
                    }
                }
            }
        }
        item.help?.let { Text(it, color = c.dim, style = SmallStyle, modifier = Modifier.padding(top = 2.dp)) }
        if (rejected != null) {
            Text(rejected, color = c.error, style = SmallStyle, modifier = Modifier.padding(top = 2.dp).testTag("rejected_${item.key}"))
        }
        if (busy) Text(stringResource(R.string.saving), color = c.dim, style = SmallStyle)
        if (!item.isDefault) {
            TextButton(
                onClick = { onSet(null) },
                enabled = enabled,
                modifier = Modifier.align(Alignment.End).testTag("reset_${item.key}"),
            ) { Text(stringResource(R.string.reset_default)) }
        }
    }
}

/** 现在的值怎么写：选项用核心给的说法；没设的写「未设置」；多行的只写第一行。 */
@Composable
private fun valueText(item: SettingItem): String {
    val v = item.value ?: return stringResource(R.string.not_set)
    return when (item.kind) {
        SettingKind.CHOICE -> item.choices.firstOrNull { it.value == v }?.label ?: v.toString()
        SettingKind.MULTILINE -> v.toString().lineSequence().first().let { if (v.toString().contains('\n')) "$it…" else it }
        else -> v.toString()
    }.ifEmpty { stringResource(R.string.not_set) }
}

/** 核心的「界面语言」那一项。 */
private const val LANGUAGE = "ui.language"
