package io.github.miyu_agent.litemiyu.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.platform.AppearanceStore
import io.github.miyu_agent.litemiyu.platform.Platform
import io.github.miyu_agent.litemiyu.ui.Haptics
import io.github.miyu_agent.litemiyu.ui.LmIcons
import io.github.miyu_agent.litemiyu.ui.Navigator
import io.github.miyu_agent.litemiyu.ui.chat.SmallStyle
import io.github.miyu_agent.litemiyu.ui.markdown.BodyStyle
import io.github.miyu_agent.litemiyu.ui.theme.ColorSource
import io.github.miyu_agent.litemiyu.ui.theme.DarkMode
import io.github.miyu_agent.litemiyu.ui.theme.LocalDark
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm
import io.github.miyu_agent.litemiyu.ui.theme.Looks
import io.github.miyu_agent.litemiyu.ui.theme.Schemes
import io.github.miyu_agent.litemiyu.ui.theme.SimpleAccent
import io.github.miyu_agent.litemiyu.ui.theme.selectChipColors

/**
 * 设置 › 外观（docs/02 第十三节）：三项，一屏放得下——
 * - 明暗：跟随系统、浅色、深色（叫法照终端的「明暗」）；
 * - 配色方案：壁纸的颜色、简洁。壁纸给不出颜色时「壁纸的颜色」点不了，下面写明原因，用的是「简洁」；
 * - 强调色：「简洁」的几个预设色块，只在用「简洁」时能点。
 * 选了当场生效。是应用自己的偏好，核心不支持设置扩展时也能进。
 */
@Composable
fun AppearancePage(platform: Platform, nav: Navigator) {
    SettingsPage(stringResource(R.string.look_title), onBack = { nav.pop() }) {
        LookOptions(platform.appearance)
    }
}

@Composable
private fun LookOptions(store: AppearanceStore) {
    val look by store.look.collectAsState()
    val haptics = Haptics.current()
    val sdk = android.os.Build.VERSION.SDK_INT
    val ready = Looks.wallpaperReady(look, sdk)
    val simple = look.source == ColorSource.SIMPLE || !ready
    SectionLabel(stringResource(R.string.look_mode))
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
    ) {
        for ((mode, label) in listOf(
            DarkMode.SYSTEM to R.string.look_mode_system,
            DarkMode.LIGHT to R.string.look_mode_light,
            DarkMode.DARK to R.string.look_mode_dark,
        )) {
            FilterChip(
                selected = look.mode == mode,
                onClick = { haptics.tick(); store.setMode(mode) },
                label = { Text(stringResource(label)) },
                colors = selectChipColors(),
                modifier = Modifier.heightIn(min = 48.dp).testTag("look_mode_${mode.name.lowercase()}"),
            )
        }
    }
    SectionLabel(stringResource(R.string.look_scheme))
    SchemeRow(
        title = stringResource(R.string.look_wallpaper),
        // 给不出颜色时写原因：版本不够，或者现在的壁纸（例如动态壁纸）不给颜色。
        note = when {
            !store.wallpaperSupported -> stringResource(R.string.look_wallpaper_unsupported)
            !ready -> stringResource(R.string.look_wallpaper_none)
            else -> null
        },
        selected = !simple,
        enabled = ready,
        swatch = look.wallpaper?.takeIf { ready }?.let { Color(Schemes.primaryOf(it, LocalDark.current)) },
        tag = "look_wallpaper",
    ) { haptics.tick(); store.setSource(ColorSource.WALLPAPER) }
    SchemeRow(
        title = stringResource(R.string.look_simple),
        note = null,
        selected = simple,
        enabled = true,
        swatch = null,
        tag = "look_simple",
    ) { haptics.tick(); store.setSource(ColorSource.SIMPLE) }
    SectionLabel(stringResource(R.string.look_accent))
    AccentSwatches(look.accent, enabled = simple) { haptics.tick(); store.setAccent(it) }
    if (!simple) Hint(stringResource(R.string.look_accent_simple_only))
}

/** 配色方案的一项：单选；[note] 给了就在名字下面写一行；右边的小圆点是壁纸生成的主色。 */
@Composable
private fun SchemeRow(
    title: String,
    note: String?,
    selected: Boolean,
    enabled: Boolean,
    swatch: Color?,
    tag: String,
    onPick: () -> Unit,
) {
    val c = LocalLm.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clickable(enabled = enabled && !selected, role = Role.RadioButton, onClick = onPick)
            .testTag(tag)
            .padding(start = 4.dp, end = 16.dp),
    ) {
        RadioButton(selected = selected, onClick = null, enabled = enabled, modifier = Modifier.padding(horizontal = 12.dp))
        Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
            Text(title, color = if (enabled) c.text else c.dim, style = BodyStyle, fontWeight = if (selected) FontWeight.Medium else null)
            if (note != null) Text(note, color = c.dim, style = SmallStyle)
        }
        if (swatch != null) {
            Box(
                Modifier
                    .padding(start = 12.dp)
                    .size(20.dp)
                    .background(swatch, CircleShape)
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape),
            )
        }
    }
}

/** 「简洁」的强调色：一排预设的色块（现在的明暗下的颜色），选中的那个大一圈、带勾。[enabled] 为假时淡着、点不了。 */
@Composable
private fun AccentSwatches(accent: SimpleAccent, enabled: Boolean, onPick: (SimpleAccent) -> Unit) {
    val dark = LocalDark.current
    val names = stringArrayResource(R.array.simple_accents)
    Row(
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp).alpha(if (enabled) 1f else 0.38f),
    ) {
        for ((k, a) in SimpleAccent.entries.withIndex()) {
            val picked = enabled && a == accent
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(48.dp)
                    .clickable(enabled = enabled, role = Role.RadioButton) { onPick(a) }
                    .semantics {
                        contentDescription = names.getOrElse(k) { a.id }
                        selected = picked
                    }
                    .testTag("accent_${a.id}"),
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(if (picked) 38.dp else 32.dp)
                        .background(Color(a.color(dark)), CircleShape)
                        .then(if (picked) Modifier.border(2.dp, MaterialTheme.colorScheme.onSurface, CircleShape) else Modifier),
                ) {
                    if (picked) Icon(LmIcons.Check, null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}
