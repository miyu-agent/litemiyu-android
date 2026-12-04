package io.github.miyu_agent.litemiyu.ui.drawer

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.ui.LmIcons
import io.github.miyu_agent.litemiyu.ui.chat.SmallStyle
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm

/**
 * 「会话」那一行（照 miyu-web `sidebar.js` 的 `drawGroup`、`sidebar.css` 的 `.session-group-tools`）：左边写 [label]（「会话 12」，多选时
 * 「已选 3 个」、删得慢时「正在删除 3/50」），右边平常一个进多选的按钮（触屏上一直露着，同 miyu-web 触屏），多选时换成全选、删除
 * （红，一个没勾时点不了）、退出三个图标按钮，位置不动。按钮的触摸范围 48dp，图标 18dp、暗色。
 * 放不下时（大字体、长的语言）：三个按钮不缩，左边的字一行、从末尾截短。
 */
@Composable
internal fun SessionsHeader(
    label: String,
    picking: Boolean,
    canPick: Boolean,
    anyPicked: Boolean,
    onEnter: () -> Unit,
    onAll: () -> Unit,
    onDelete: () -> Unit,
    onExit: () -> Unit,
) {
    val c = LocalLm.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(start = 28.dp, end = 16.dp),
    ) {
        Text(
            label,
            // 多选时那几个字亮一档（miyu-web `.sidebar.is-selecting` 那一行）
            color = if (picking) c.text else c.dim,
            style = SmallStyle,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).testTag("sessions_label"),
        )
        if (picking) {
            ToolButton(DrawerIcons.CheckCheck, stringResource(R.string.drawer_select_all), c.dim, "pick_all", onClick = onAll)
            ToolButton(DrawerIcons.Trash, stringResource(R.string.session_delete), c.error, "pick_delete", enabled = anyPicked, onClick = onDelete)
            ToolButton(DrawerIcons.X, stringResource(R.string.drawer_select_exit), c.dim, "pick_exit", onClick = onExit)
        } else if (canPick) {
            ToolButton(DrawerIcons.ListChecks, stringResource(R.string.drawer_select_mode), c.dim, "pick_enter", onClick = onEnter)
        }
    }
}

/** 一个图标按钮：点不了的淡到 35%（miyu-web `.session-group-button:disabled`）。 */
@Composable
private fun ToolButton(icon: ImageVector, label: String, tint: Color, tag: String, enabled: Boolean = true, onClick: () -> Unit) {
    IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.size(48.dp).testTag(tag)) {
        Icon(icon, label, tint = tint, modifier = Modifier.size(18.dp).alpha(if (enabled) 1f else DISABLED_ALPHA))
    }
}

private const val DISABLED_ALPHA = 0.35f

/**
 * 最下面「设置」那一行：右端一个换明暗的按钮（miyu-web 左栏底下那一行的 `themeButton`，`drawThemeButton`：深色时画太阳、浅色时画月亮，
 * 说明「换成浅色」「换成深色」）。按钮在「设置」那一项外面，点它不进设置；触摸范围 48dp。
 */
@Composable
internal fun SettingsRow(dark: Boolean, onSettings: () -> Unit, onToggleTheme: () -> Unit) {
    val c = LocalLm.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
    ) {
        NavigationDrawerItem(
            label = { Text(stringResource(R.string.settings_title), maxLines = 1, overflow = TextOverflow.Ellipsis) },
            icon = { Icon(LmIcons.Gear, null) },
            selected = false,
            onClick = onSettings,
            modifier = Modifier.weight(1f).testTag("open_settings"),
        )
        IconButton(onClick = onToggleTheme, modifier = Modifier.size(48.dp).testTag("toggle_theme")) {
            Icon(
                if (dark) DrawerIcons.Sun else DrawerIcons.Moon,
                stringResource(if (dark) R.string.theme_to_light else R.string.theme_to_dark),
                tint = c.dim,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}
