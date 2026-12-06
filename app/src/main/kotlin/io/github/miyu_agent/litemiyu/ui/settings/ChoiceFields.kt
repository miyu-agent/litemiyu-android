package io.github.miyu_agent.litemiyu.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenu
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.miyu_agent.litemiyu.ui.LmIcons
import io.github.miyu_agent.litemiyu.ui.chat.SmallStyle
import io.github.miyu_agent.litemiyu.ui.markdown.BodyStyle
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm

// 从几样里选的三种画法（docs/02 第四节「从几样里选」）：表单里的单选是下拉的框（[DropdownField]），几样里选几样是一列带勾的行
// （[CheckRows]），两三样互斥、每样一两个字的是分段按钮（[Segments]）。不用散着平铺的芯片。

/** 一个选项：交回的值、显示的名字、名字下面一行暗色的说明（核心给了才有）。 */
data class Pick<T>(val value: T, val label: String, val note: String? = null)

/**
 * 表单里的单选：和同一张表单里的文字框（[Field]）同样的框、同样的标签位置，右端一个朝下的箭头；点开是贴着框的菜单，现在选的
 * 那一项右边打勾，有说明的下面一行暗色的小字。框是只读的，点了不弹键盘；屏幕矮时菜单自己滚（Material 3 `ExposedDropdownMenu`
 * 照框上下剩下的地方定高）。读屏读的是标签、现在的值和「下拉列表」。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun <T> DropdownField(
    label: String,
    options: List<Pick<T>>,
    selected: T,
    enabled: Boolean,
    tag: String,
    onPick: (T) -> Unit,
) {
    var open by rememberSaveable { mutableStateOf(false) }
    val current = options.firstOrNull { it.value == selected }
    ExposedDropdownMenuBox(
        expanded = open && enabled,
        onExpandedChange = { open = it && enabled },
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
    ) {
        OutlinedTextField(
            value = current?.label.orEmpty(),
            onValueChange = {},
            readOnly = true,
            singleLine = true,
            enabled = enabled,
            label = { Text(label) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = open && enabled) },
            modifier = Modifier
                .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable, enabled)
                .fillMaxWidth()
                .testTag(tag),
        )
        ExposedDropdownMenu(
            expanded = open && enabled,
            onDismissRequest = { open = false },
            modifier = Modifier.semantics { testTagsAsResourceId = true }.testTag("${tag}_menu"),
        ) {
            for (o in options) {
                PickItem(o, on = o.value == selected, tag = tag, padding = ExposedDropdownMenuDefaults.ItemContentPadding) {
                    open = false
                    if (o.value != selected) onPick(o.value)
                }
            }
        }
    }
}

/**
 * 设置里一行「名字 …… 现在的值 ▾」点开的菜单（通用页核心给的单选、模型资料的思考程度；miyu-web 设置 `rows.js` 的 `select()`、
 * 换模型面板的 [io.github.miyu_agent.litemiyu.ui.sheets.EffortRow]）：放在值的那一格里，贴着值往下弹（下面放不下往上），现在的那一项打勾。
 */
@Composable
fun <T> ChoiceMenu(expanded: Boolean, options: List<Pick<T>>, selected: T, tag: String, onDismiss: () -> Unit, onPick: (T) -> Unit) {
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        modifier = Modifier.semantics { testTagsAsResourceId = true }.testTag("${tag}_menu"),
    ) {
        for (o in options) {
            PickItem(o, on = o.value == selected, tag = tag, padding = MenuDefaults.DropdownMenuItemContentPadding) {
                if (o.value == selected) onDismiss() else onPick(o.value)
            }
        }
    }
}

/** 菜单里的一项：名字（下面一行暗色的说明），现在的那一项右边打勾。 */
@Composable
private fun <T> PickItem(o: Pick<T>, on: Boolean, tag: String, padding: PaddingValues, onClick: () -> Unit) {
    val c = LocalLm.current
    DropdownMenuItem(
        text = {
            Column(Modifier.padding(vertical = 4.dp)) {
                Text(o.label, color = c.text, style = BodyStyle, fontWeight = if (on) FontWeight.Medium else null)
                o.note?.let { Text(it, color = c.dim, style = SmallStyle) }
            }
        },
        onClick = onClick,
        trailingIcon = {
            if (on) Icon(LmIcons.Check, null, tint = c.accent, modifier = Modifier.size(18.dp)) else Spacer(Modifier.width(18.dp))
        },
        contentPadding = padding,
        modifier = Modifier.heightIn(min = 48.dp).semantics { selected = on }.testTag("${tag}_${o.value.toString().lowercase()}"),
    )
}

/** 设置里那一行的值后面朝下的小箭头：这一项点开是菜单。 */
@Composable
fun DropArrow(enabled: Boolean) {
    val c = LocalLm.current
    Icon(LmIcons.ChevronDown, null, tint = if (enabled) c.dim else c.faint, modifier = Modifier.padding(start = 4.dp).size(18.dp))
}

/**
 * 几样里选几样：一列，一样一行，左边勾选框、右边名字，整行能点（48dp 高）。[dim] 为真的那几样名字暗着画（模型资料里继承来的、
 * 自己没写的值）。
 */
@Composable
fun <T> CheckRows(options: List<Pick<T>>, on: Set<T>, enabled: Boolean, tag: String, dim: Boolean = false, onToggle: (T, Boolean) -> Unit) {
    val c = LocalLm.current
    Column(Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
        for (o in options) {
            val ticked = o.value in on
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .toggleable(value = ticked, enabled = enabled, role = Role.Checkbox) { onToggle(o.value, it) }
                    .testTag("${tag}_${o.value.toString().lowercase()}")
                    .padding(end = 12.dp),
            ) {
                Checkbox(checked = ticked, onCheckedChange = null, enabled = enabled, modifier = Modifier.padding(horizontal = 12.dp))
                Column(Modifier.weight(1f)) {
                    Text(o.label, color = if (enabled && !(dim && ticked)) c.text else c.dim, style = BodyStyle)
                    o.note?.let { Text(it, color = c.dim, style = SmallStyle) }
                }
            }
        }
    }
}

/** 两三样互斥、每样一两个字（外观的明暗、导出时工具怎么写）：Material 3 的分段按钮，选中的那一段垫底色。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun <T> Segments(options: List<Pick<T>>, selected: T, enabled: Boolean, tag: String, modifier: Modifier = Modifier, onPick: (T) -> Unit) {
    SingleChoiceSegmentedButtonRow(modifier.fillMaxWidth()) {
        for ((i, o) in options.withIndex()) {
            SegmentedButton(
                selected = o.value == selected,
                onClick = { if (o.value != selected) onPick(o.value) },
                shape = SegmentedButtonDefaults.itemShape(index = i, count = options.size),
                enabled = enabled,
                // 不画勾：选中的那一段垫底色已经看得出；省下的地方给字（英文「Follow system」在三分之一宽里画勾就放不下）。
                // 再放不下（字体 1.3）折成两行，不截字
                icon = {},
                label = { Text(o.label, maxLines = 2, textAlign = TextAlign.Center) },
                modifier = Modifier.heightIn(min = 48.dp).testTag("${tag}_${o.value.toString().lowercase()}"),
            )
        }
    }
}
