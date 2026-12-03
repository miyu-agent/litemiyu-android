package io.github.miyu_agent.litemiyu.ui.settings

import io.github.miyu_agent.litemiyu.ui.theme.selectChipColors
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.platform.AppearanceStore
import io.github.miyu_agent.litemiyu.ui.Haptics
import io.github.miyu_agent.litemiyu.ui.chat.SmallStyle
import io.github.miyu_agent.litemiyu.ui.markdown.BodyStyle
import io.github.miyu_agent.litemiyu.ui.theme.Builtin
import io.github.miyu_agent.litemiyu.ui.theme.ColorSource
import io.github.miyu_agent.litemiyu.ui.theme.DarkMode
import io.github.miyu_agent.litemiyu.ui.theme.LocalDark
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm
import io.github.miyu_agent.litemiyu.ui.theme.Look
import io.github.miyu_agent.litemiyu.ui.theme.PaletteChoice
import io.github.miyu_agent.litemiyu.ui.theme.Looks
import io.github.miyu_agent.litemiyu.ui.theme.Schemes

/**
 * 外观的几个选项（设置 › 外观和首次引导的「配色方案」一步共用）：预览、配色来源（跟随壁纸、内置、自选强调色）、明暗。
 * 选了当场生效：偏好一改，整个应用（包括这一页和预览）马上换配色。[previewFirst]：设置页预览在上面；引导里放在最下面
 * （引导的一步上面已经有标题和说明，选项先露出来）。
 */
@Composable
fun LookControls(store: AppearanceStore, modifier: Modifier = Modifier, previewFirst: Boolean = true) {
    val look by store.look.collectAsState()
    val haptics = Haptics.current()
    Column(modifier.fillMaxWidth()) {
        if (previewFirst) LookPreview()
        SectionLabel(stringResource(R.string.look_source))
        SourceRow(
            title = stringResource(R.string.look_wallpaper),
            note = wallpaperNote(look, store.wallpaperSupported),
            selected = look.source == ColorSource.WALLPAPER,
            enabled = store.wallpaperSupported,
            swatch = look.wallpaper?.let { primarySwatch(it) },
            tag = "look_wallpaper",
        ) { haptics.tick(); store.setSource(ColorSource.WALLPAPER) }
        if (look.source == ColorSource.WALLPAPER && store.systemColorsSupported) {
            SwitchRow(
                title = stringResource(R.string.look_system_colors),
                note = stringResource(R.string.look_system_colors_note),
                checked = look.systemColors,
                tag = "look_system_colors",
            ) { haptics.tick(); store.setSystemColors(it) }
        }
        SourceRow(
            title = stringResource(R.string.look_builtin),
            note = stringResource(R.string.look_builtin_note),
            selected = look.source == ColorSource.BUILTIN,
            enabled = true,
            swatch = if (LocalDark.current) Builtin.dark.accent else Builtin.light.accent,
            tag = "look_builtin",
        ) { haptics.tick(); store.setSource(ColorSource.BUILTIN) }
        SourceRow(
            title = stringResource(R.string.look_custom),
            note = stringResource(R.string.look_custom_note),
            selected = look.source == ColorSource.CUSTOM,
            enabled = true,
            swatch = primarySwatch(look.accent),
            tag = "look_custom",
        ) { haptics.tick(); store.setSource(ColorSource.CUSTOM) }
        if (look.source == ColorSource.CUSTOM) {
            AccentPicker(look.accent, onPick = { seed, done -> store.setAccent(seed, persist = done) })
        }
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
        if (!previewFirst) {
            SectionLabel(stringResource(R.string.look_preview))
            LookPreview()
        }
    }
}

/** 「跟随壁纸」下面那一行：版本不够的说明用不了；读不到壁纸颜色的说明现在用的是哪一套。 */
@Composable
private fun wallpaperNote(look: Look, supported: Boolean): String = when {
    !supported -> stringResource(R.string.look_wallpaper_unsupported)
    look.source == ColorSource.WALLPAPER && look.wallpaper == null && !look.systemColors -> stringResource(
        if (Looks.resolve(look, android.os.Build.VERSION.SDK_INT) == PaletteChoice.SystemDynamic) {
            R.string.look_wallpaper_none_system
        } else {
            R.string.look_wallpaper_none_builtin
        },
    )
    else -> stringResource(R.string.look_wallpaper_note)
}

/** 种子在现在的明暗下当主色是什么颜色（选项右边的小圆点、预设的色块）：只算主色这一格，不生成整套。 */
@Composable
fun primarySwatch(seed: Int): Color {
    val dark = LocalDark.current
    return Color(Schemes.primaryOf(seed, dark))
}

/** 配色来源的一项：单选、两行字（第二行可以折行），右边一个小圆点是这一套的主色。 */
@Composable
private fun SourceRow(
    title: String,
    note: String,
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
            .heightIn(min = 56.dp)
            .clickable(enabled = enabled && !selected, role = Role.RadioButton, onClick = onPick)
            .testTag(tag)
            .padding(start = 4.dp, end = 16.dp),
    ) {
        RadioButton(selected = selected, onClick = null, enabled = enabled, modifier = Modifier.padding(horizontal = 12.dp))
        Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
            Text(title, color = if (enabled) c.text else c.dim, style = BodyStyle, fontWeight = if (selected) FontWeight.Medium else null)
            Text(note, color = c.dim, style = SmallStyle)
        }
        if (swatch != null && enabled) {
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

/** 一个开关：两行字、右边开关；整行都能点。 */
@Composable
private fun SwitchRow(title: String, note: String, checked: Boolean, tag: String, onChange: (Boolean) -> Unit) {
    val c = LocalLm.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(role = Role.Switch) { onChange(!checked) }
            .testTag(tag)
            .padding(start = 64.dp, end = 16.dp, top = 4.dp, bottom = 8.dp),
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, color = c.text, style = BodyStyle)
            Text(note, color = c.dim, style = SmallStyle)
        }
        Switch(checked = checked, onCheckedChange = null)
    }
}
