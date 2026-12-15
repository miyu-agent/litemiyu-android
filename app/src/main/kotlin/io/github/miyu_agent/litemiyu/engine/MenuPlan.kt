package io.github.miyu_agent.litemiyu.engine

/**
 * 设置首页里核心给的那几页之后的几项（照终端主菜单 `settings/mod.rs` 的 `layout`：……提示词、预设、MCP、技能），和最下面被忽略的配置项。
 * 每一样核心带了能力号才列（旧的核心照原来：没有预设、MCP，最下面什么都不画）。
 */
object MenuPlan {
    enum class Extra { PRESETS, MCP, SKILLS, TOOLS }

    /**
     * [presets] 是握手的 `presets` 能力号；[mcp] 是核心带不带 `mcp`，[mcpEmpty] 是 MCP 服务的列表是不是空的（一个服务、一行写错的都没有；
     * 还没取到是 null）：同终端，配置里没有 MCP 服务的不列 MCP（取到以前也不列）。
     */
    fun extras(presets: Int, mcp: Boolean, mcpEmpty: Boolean?, skills: Boolean, tools: Boolean = false, toolsEmpty: Boolean? = null): List<Extra> = listOfNotNull(
        Extra.PRESETS.takeIf { presets >= 1 },
        Extra.MCP.takeIf { mcp && mcpEmpty == false },
        Extra.SKILLS.takeIf { skills },
        // 随应用带的工具（核心 AD-107）：同 MCP，取到了、不是空表才列（没带工具、核心没拿到目录的没有这一页）
        Extra.TOOLS.takeIf { tools && toolsEmpty == false },
    )

    /**
     * 预设能不能编辑（看各项、新建、改名、删除、开关，docs/01 第二十九节）：核心的 `presets` 能力号到 3 才能；旧的核心照帮手一百一十九做的样子
     * （预设页只能看列表、点一个设成默认，没有新建、打开、删除的入口）。
     */
    fun presetsEditable(presets: Int): Boolean = presets >= io.github.miyu_agent.litemiyu.acp.PresetsApi.EDIT_VERSION

    /** 最下面红字的几行（核心带 `ignored` 才有；没有的一行都不画、不占地方）。 */
    fun ignored(capable: Boolean, lines: List<String>): List<String> = if (capable) lines.filter { it.isNotBlank() } else emptyList()
}
