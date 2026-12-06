package io.github.miyu_agent.litemiyu.ui.sheets

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.activity.compose.BackHandler
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.window.PopupProperties
import androidx.compose.ui.unit.dp
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.acp.ConfigOption
import io.github.miyu_agent.litemiyu.engine.EffortOrder
import io.github.miyu_agent.litemiyu.ui.LmIcons
import io.github.miyu_agent.litemiyu.ui.markdown.BodyStyle
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm

/**
 * 换模型面板里思考程度那一行（照 miyu-web `model-menu.js`：模型列表下面一根细线，一行「思考程度　现在那一档 ›」，点开往旁边弹出
 * 一个小菜单列这个模型有的几档，现在那一档打勾；选了一档不关，勾挪过去，那一行右边的字跟着换）。只有当前模型有思考程度时才有这一行。
 * 几档的名字照 miyu-web 的字（核心给的是档位的编号），「继承默认设置」用核心的原话。
 */
@Composable
fun EffortRow(effort: ConfigOption.Select, onPick: (configId: String, value: String) -> Unit, startOpen: Boolean = false) {
    val c = LocalLm.current
    // 打 `/effort` 开的面板：那几档直接展开（[startOpen]，ModelSheet）
    var open by remember { mutableStateOf(startOpen) }
    val options = remember(effort.options) { EffortOrder.sort(effort.options) { it.value } }
    val current = effort.options.firstOrNull { it.value == effort.currentValue }
    HorizontalDivider(color = c.faint.copy(alpha = 0.3f), modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
    Box {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clickable { open = true }
                .padding(horizontal = 20.dp)
                .testTag("effort_row"),
        ) {
            Text(stringResource(R.string.effort), color = c.text, style = BodyStyle)
            Spacer(Modifier.weight(1f))
            Text(current?.let { effortName(it.value, it.name) }.orEmpty(), color = c.dim, style = BodyStyle)
            Icon(LmIcons.Chevron, null, tint = c.dim, modifier = Modifier.padding(start = 4.dp).size(18.dp))
        }
        // 点面板外面一下连面板一起关（miyu-web 点菜单外面整个菜单收起，小菜单跟着收）：小菜单不抢焦点，外面那一下落到面板的遮罩上；
        // 点面板里别处（换一个模型）照样收起小菜单。返回键先收小菜单。
        BackHandler(open) { open = false }
        DropdownMenu(
            expanded = open,
            onDismissRequest = { open = false },
            properties = PopupProperties(focusable = false),
            modifier = Modifier.semantics { testTagsAsResourceId = true }.testTag("effort_menu"),
            offset = androidx.compose.ui.unit.DpOffset(220.dp, 0.dp),
        ) {
            for (o in options) {
                val on = o.value == effort.currentValue
                DropdownMenuItem(
                    text = { Text(effortName(o.value, o.name), color = c.text, style = BodyStyle) },
                    onClick = { if (!on) onPick(ConfigOption.EFFORT, o.value) },
                    trailingIcon = {
                        if (on) Icon(LmIcons.Check, null, tint = c.accent, modifier = Modifier.size(18.dp)) else Spacer(Modifier.width(18.dp))
                    },
                    modifier = Modifier.testTag("effort_${o.value}"),
                )
            }
        }
    }
}

/** 一档的名字：认得的照 miyu-web 的字，「继承默认设置」和认不出的用核心给的（换模型的面板、输入框第二行的模型都读这里）。 */
@Composable
internal fun effortName(value: String, core: String): String = when (value) {
    "off" -> stringResource(R.string.effort_off)
    "minimal" -> stringResource(R.string.effort_minimal)
    "low" -> stringResource(R.string.effort_low)
    "medium" -> stringResource(R.string.effort_medium)
    "high" -> stringResource(R.string.effort_high)
    "xhigh" -> stringResource(R.string.effort_xhigh)
    "max" -> stringResource(R.string.effort_max)
    "on" -> stringResource(R.string.effort_on)
    EffortOrder.DEFAULT -> core
    else -> core
}
