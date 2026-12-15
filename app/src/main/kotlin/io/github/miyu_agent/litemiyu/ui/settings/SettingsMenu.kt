package io.github.miyu_agent.litemiyu.ui.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.stringResource
import io.github.miyu_agent.litemiyu.R
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import io.github.miyu_agent.litemiyu.engine.CoreStatus
import io.github.miyu_agent.litemiyu.engine.Engine
import io.github.miyu_agent.litemiyu.engine.McpHub
import io.github.miyu_agent.litemiyu.engine.ToolsHub
import io.github.miyu_agent.litemiyu.engine.MenuPlan
import io.github.miyu_agent.litemiyu.engine.SettingsHub
import io.github.miyu_agent.litemiyu.ui.chat.SmallStyle
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm
import io.github.miyu_agent.litemiyu.engine.SettingsState
import io.github.miyu_agent.litemiyu.linux.LinuxHub
import io.github.miyu_agent.litemiyu.platform.Platform
import io.github.miyu_agent.litemiyu.ui.Navigator
import io.github.miyu_agent.litemiyu.ui.Page

/**
 * 设置的主菜单（docs/02 第三节的 4）：照终端的写法，一项两行（名字、下面一行暗色的说明）。
 * 「关于」在核心不支持设置扩展时也能进（它不调设置扩展）。核心给的几页照终端主菜单的先后：……提示词、预设、MCP、技能（[MenuPlan]，
 * 核心带了能力号才列；配置里一个 MCP 服务都没有的不列 MCP，同终端）；最下面红字列被忽略的配置项（终端主菜单最下面那几行，docs/02 第三十节）。
 */
@Composable
fun SettingsMenu(state: SettingsState, hub: SettingsHub, nav: Navigator, platform: Platform, engine: Engine, ready: CoreStatus.Ready?) {
    val filesGranted by platform.files.granted.collectAsState()
    val mcpHub = remember(engine) { McpHub(engine.scope) { engine.client } }
    val mcp by mcpHub.state.collectAsState()
    val mcpOn = ready?.mcp == true
    val toolsHub = remember(engine) { ToolsHub(engine.scope) { engine.client } }
    val tools by toolsHub.state.collectAsState()
    val toolsOn = ready?.tools == true
    val ignoredOn = ready?.ignored == true
    // 进来时读一回供应商列表：配置读不懂时上面要显示原因。核心带 MCP、被忽略的配置项的，再取一回 MCP 服务的列表（有没有服务）、一般设置（被忽略的几行）
    LaunchedEffect(state.supported, mcpOn, ignoredOn, toolsOn) {
        if (state.supported != true) return@LaunchedEffect
        hub.loadProviders()
        if (mcpOn) mcpHub.load()
        // 随应用带的工具：取到了、不是空表才列这一页（核心没拿到目录的是空表）
        if (toolsOn) toolsHub.load()
        if (ignoredOn) hub.loadItems()
    }
    val extras = MenuPlan.extras(ready?.presets ?: 0, mcpOn, mcp.list?.empty, ready?.skills == true, toolsOn, tools.list?.isEmpty())
    SettingsPage(stringResource(R.string.settings_title), onBack = { nav.pop() }) {
        SettingsGate(state) {
            MenuRow(stringResource(R.string.menu_providers), stringResource(R.string.menu_providers_note), "menu_providers",
                onClick = { nav.push(Page.Providers) }) { Chevron() }
            MenuRow(stringResource(R.string.menu_general), stringResource(R.string.menu_general_note), "menu_general",
                onClick = { nav.push(Page.General) }) { Chevron() }
            MenuRow(stringResource(R.string.menu_prompt), stringResource(R.string.menu_prompt_note), "menu_prompt",
                onClick = { nav.push(Page.Prompt) }) { Chevron() }
            for (extra in extras) when (extra) {
                MenuPlan.Extra.PRESETS -> MenuRow(stringResource(R.string.presets_title),
                    stringResource(if (MenuPlan.presetsEditable(ready?.presets ?: 0)) R.string.presets_note_edit else R.string.presets_note), "menu_presets",
                    onClick = { nav.push(Page.Presets) }) { Chevron() }
                MenuPlan.Extra.MCP -> MenuRow(stringResource(R.string.mcp_title), stringResource(R.string.mcp_note), "menu_mcp",
                    onClick = { nav.push(Page.Mcp) }) { Chevron() }
                // 技能（docs/02 第二十四节，终端设置的「技能」页）：核心能列、能开关时才有
                MenuPlan.Extra.SKILLS -> MenuRow(stringResource(R.string.skills_title), stringResource(R.string.skills_note), "menu_skills",
                    onClick = { nav.push(Page.Skills) }) { Chevron() }
                // 随应用带的工具（终端设置的「工具」页）：核心能列、能开关、列出来不是空的才有
                MenuPlan.Extra.TOOLS -> MenuRow(stringResource(R.string.tools_title), stringResource(R.string.tools_note), "menu_tools",
                    onClick = { nav.push(Page.Tools) }) { Chevron() }
            }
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
        // 被忽略的配置项：同终端主菜单最下面，空一行，红字一项一句，放不下的折行；没有的一行都不画（整份读不懂时核心给的是空表，上面另有那一句）
        val ignored = if (state.supported == true) MenuPlan.ignored(ignoredOn, state.ignored) else emptyList()
        if (ignored.isNotEmpty()) {
            Spacer(Modifier.height(12.dp))
            for ((i, line) in ignored.withIndex()) {
                Text(line, color = LocalLm.current.error, style = SmallStyle, modifier = Modifier.padding(horizontal = 16.dp, vertical = 3.dp).testTag("ignored_$i"))
            }
            Spacer(Modifier.height(16.dp))
        }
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
