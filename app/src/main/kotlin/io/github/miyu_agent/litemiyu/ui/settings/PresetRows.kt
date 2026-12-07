package io.github.miyu_agent.litemiyu.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.acp.PresetFeature
import io.github.miyu_agent.litemiyu.acp.PresetGroup
import io.github.miyu_agent.litemiyu.ui.Haptics
import io.github.miyu_agent.litemiyu.ui.LmIcons
import io.github.miyu_agent.litemiyu.ui.chat.SmallStyle
import io.github.miyu_agent.litemiyu.ui.markdown.BodyStyle
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm

// 一个预设那一页的几种行（[PresetPage]）：名字那一行、组名、一项。照终端预设的窗（`ui/settings/presets.rs`）和技能页、MCP 页的一行（[SkillsPage]、[McpPage]）。

/** 名字那一行：左边核心给的「名称」，右边预设的名字；自己定义的点了改名（[onClick]），自带的点不了。 */
@Composable
internal fun PresetNameRow(label: String, name: String, onClick: (() -> Unit)?) {
    val c = LocalLm.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .testTag("preset_name_row")
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Text(label, color = c.text, style = BodyStyle, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
        Text(
            name,
            color = c.text,
            style = BodyStyle,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 12.dp).widthIn(max = 220.dp).testTag("preset_name"),
        )
    }
}

/** 一组的名字（强调色小字，同 [SectionLabel]），后面暗色「开着的/一共」（终端「内置工具  1/12」）。第 5 组（已经没有的）没有名字：只空出一组的间隔。 */
@Composable
internal fun PresetGroupLabel(g: PresetGroup) {
    val c = LocalLm.current
    val text = buildAnnotatedString {
        withStyle(SpanStyle(color = c.accent, fontWeight = FontWeight.Medium)) { append(g.title.orEmpty()) }
        if (g.title != null) withStyle(SpanStyle(color = c.dim)) { append("  ${g.on}/${g.total}") }
    }
    Text(text, style = SmallStyle, modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 4.dp).testTag("preset_group_${g.group}"))
}

/**
 * 一项：名字（关着的暗着，同终端 `[ ]` 连名字一起暗）、右边开关；下面一行小字：编号（和名字不一样时，终端写在窗的右上角）和核心给的那一句
 * （`warn` 为真警示色，否则暗色）。已经没有的那一项：下面写「已不存在」（应用自己的字：核心那一句的后半截讲的是终端的按键），右边一个「移除」，
 * 点这一行或者「移除」都把它从名单里去掉。[editable] 为假（自带的两个）：不画开关，开着的画一个勾，读屏读「开启」「关闭」。
 */
@Composable
internal fun PresetFeatureRow(f: PresetFeature, editable: Boolean, enabled: Boolean, busy: Boolean, onToggle: () -> Unit) {
    val c = LocalLm.current
    val haptics = Haptics.current()
    val state = stringResource(if (f.on) R.string.preset_state_on else R.string.preset_state_off)
    val missing = stringResource(R.string.preset_missing)
    val clickable = editable && enabled
    val note = if (f.missing) missing else f.note
    val warn = f.missing || f.warn
    val below = buildAnnotatedString {
        if (f.name != f.label) withStyle(SpanStyle(color = c.dim)) { append(f.name) }
        if (note != null) {
            if (length > 0) withStyle(SpanStyle(color = c.dim)) { append(" · ") }
            withStyle(SpanStyle(color = if (warn) c.warn else c.dim)) { append(note) }
        }
    }
    // 名字和下面那一行小字摞在左边，开关（「移除」、勾）竖着居中在右边：小字紧贴名字，不被开关的 48dp 撑开
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .then(
                if (clickable) {
                    Modifier.clickable { if (!f.missing) haptics.toggle(!f.on); onToggle() }
                } else {
                    Modifier
                },
            )
            .then(if (!editable) Modifier.semantics { stateDescription = state } else Modifier)
            .testTag("pf_${f.id}")
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                f.label,
                color = if (f.on) c.text else c.dim,
                style = BodyStyle,
                fontWeight = FontWeight.Medium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (below.isNotEmpty()) Text(below, style = SmallStyle, modifier = Modifier.padding(top = 2.dp).testTag("pf_note_${f.id}"))
            if (busy) Text(stringResource(R.string.saving), color = c.dim, style = SmallStyle)
        }
        when {
            editable && f.missing -> TextButton(onClick = onToggle, enabled = enabled, modifier = Modifier.padding(start = 8.dp).testTag("remove_pf_${f.id}")) {
                Text(stringResource(R.string.preset_remove_missing))
            }
            editable -> Switch(
                checked = f.on,
                onCheckedChange = { haptics.toggle(it); onToggle() },
                enabled = enabled,
                modifier = Modifier.padding(start = 8.dp).testTag("switch_pf_${f.id}"),
            )
            f.on -> Icon(LmIcons.Check, null, tint = c.accent, modifier = Modifier.padding(start = 12.dp).size(20.dp).testTag("on_pf_${f.id}"))
        }
    }
}
