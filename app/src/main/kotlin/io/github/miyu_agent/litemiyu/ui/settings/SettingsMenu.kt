package io.github.miyu_agent.litemiyu.ui.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.stringResource
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.engine.SettingsHub
import io.github.miyu_agent.litemiyu.engine.SettingsState
import io.github.miyu_agent.litemiyu.linux.LinuxHub
import io.github.miyu_agent.litemiyu.platform.Platform
import io.github.miyu_agent.litemiyu.ui.Navigator
import io.github.miyu_agent.litemiyu.ui.Page

/**
 * 设置的主菜单（docs/02 第三节的 4）：照终端的写法，一项两行（名字、下面一行暗色的说明）。
 * 「关于」在核心不支持设置扩展时也能进（它不调设置扩展）。
 */
@Composable
fun SettingsMenu(state: SettingsState, hub: SettingsHub, nav: Navigator, platform: Platform, skills: Boolean = false) {
    val filesGranted by platform.files.granted.collectAsState()
    // 进来时读一回供应商列表：配置读不懂时上面要显示原因。
    LaunchedEffect(state.supported) { if (state.supported == true) hub.loadProviders() }
    SettingsPage(stringResource(R.string.settings_title), onBack = { nav.pop() }) {
        SettingsGate(state) {
            MenuRow(stringResource(R.string.menu_providers), stringResource(R.string.menu_providers_note), "menu_providers",
                onClick = { nav.push(Page.Providers) }) { Chevron() }
            MenuRow(stringResource(R.string.menu_general), stringResource(R.string.menu_general_note), "menu_general",
                onClick = { nav.push(Page.General) }) { Chevron() }
            MenuRow(stringResource(R.string.menu_prompt), stringResource(R.string.menu_prompt_note), "menu_prompt",
                onClick = { nav.push(Page.Prompt) }) { Chevron() }
            // 技能（docs/02 第二十四节，终端设置的「技能」页）：核心能列、能开关时才有
            if (skills) MenuRow(stringResource(R.string.skills_title), stringResource(R.string.skills_note), "menu_skills",
                onClick = { nav.push(Page.Skills) }) { Chevron() }
        }
        // 外观、文件访问、保持后台运行是应用自己的事（应用自己的偏好、权限、系统设置），核心不支持设置扩展时也能进。
        MenuRow(stringResource(R.string.look_title), stringResource(R.string.menu_look_note), "menu_look",
            onClick = { nav.push(Page.Appearance) }) { Chevron() }
        MenuRow(
            stringResource(R.string.files_title),
            stringResource(if (filesGranted) R.string.menu_files_granted else R.string.menu_files_not_granted),
            "menu_files",
            onClick = { nav.push(Page.FileAccess) },
        ) { Chevron() }
        // Linux 环境：应用自己装的（不经核心），核心不支持设置扩展时也能进；这台设备没有能装的发行版时不列
        if (platform.linux.available) LinuxMenuRow(platform.linux) { nav.push(Page.Linux) }
        MenuRow(stringResource(R.string.bg_title), stringResource(R.string.menu_bg_note), "menu_background",
            onClick = { nav.push(Page.Background) }) { Chevron() }
        MenuRow(stringResource(R.string.menu_about), stringResource(R.string.menu_about_note), "menu_about",
            onClick = { nav.push(Page.About) }) { Chevron() }
    }
}

/** 主菜单的「Linux 环境」：下面一行写在装的、正在用的，或者没有安装。 */
@Composable
private fun LinuxMenuRow(hub: LinuxHub, onClick: () -> Unit) {
    val tasks by hub.jobs.tasks.collectAsState()
    val states by hub.states.collectAsState()
    val installing = tasks.firstOrNull { it.active }?.let { hub.linux.table[it.id] }
    val active = states?.firstOrNull { it.active }?.distro
    val note = when {
        installing != null -> stringResource(R.string.menu_linux_installing, distroTitle(installing))
        active != null -> stringResource(R.string.menu_linux_active, distroTitle(active))
        else -> stringResource(R.string.menu_linux_none)
    }
    MenuRow(stringResource(R.string.linux_title), note, "menu_linux", onClick = onClick) { Chevron() }
}
