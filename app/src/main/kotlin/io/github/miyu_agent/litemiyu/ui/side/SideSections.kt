package io.github.miyu_agent.litemiyu.ui.side

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.ui.chat.Format
import io.github.miyu_agent.litemiyu.ui.chat.LINK_TOUCH_MIN
import io.github.miyu_agent.litemiyu.ui.chat.touchAtLeast
import io.github.miyu_agent.litemiyu.ui.chat.touchContent
import io.github.miyu_agent.litemiyu.ui.chat.SmallStyle
import io.github.miyu_agent.litemiyu.ui.drawer.RenameDialog
import io.github.miyu_agent.litemiyu.ui.markdown.BodyStyle
import io.github.miyu_agent.litemiyu.ui.markdown.MonoStyle
import io.github.miyu_agent.litemiyu.ui.onLine
import io.github.miyu_agent.litemiyu.ui.rememberLineSlot
import io.github.miyu_agent.litemiyu.ui.sheets.ContextBar
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm

// 状态面板（[StatusSheet]）的前四段，12-04 那一版放在右侧边栏里、照终端的侧边栏做的（`sidebar.rs` 的 session_lines、cwd_lines、
// context_lines、usage_lines + spent_lines）：一段一个小标题（强调色、不加粗），内容一律暗色；数照终端侧边栏的写法（`side.*` 的字），
// 都读 [SideFacts]，同用量那一行一个来源。

/**
 * 会话：名字当小标题（没起名字的写「未命名会话」，最多三行）；下面短编号
 * （点了复制完整的编号）、这个会话用的预设（「预设 全部功能」），再下面能对这个会话做的事：重命名、导出…（同抽屉里会话的菜单）。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SessionPart(f: SideFacts, on: SideActions) {
    val c = LocalLm.current
    var renaming by remember { mutableStateOf(false) }
    Text(
        f.title ?: stringResource(R.string.untitled),
        color = c.accent,
        style = BodyStyle,
        maxLines = 3,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 4.dp).testTag("side_title"),
    )
    val id = f.sessionId ?: return
    Text(
        stringResource(R.string.side_id, SideNumbers.shortId(id)),
        color = c.dim,
        style = MonoStyle,
        // 点了复制。看着的位置、行距不变，点得到的范围伸到 48dp（[LINK_TOUCH_MIN]）：多出来的全往上伸（上面是标题，不能点；
        // 下面紧跟着「改名」「导出」那一排按钮，伸下去会和它们重叠）
        modifier = Modifier
            .touchAtLeast(LINK_TOUCH_MIN, up = 1f)
            .clickable(role = Role.Button) { on.copyId(id) }
            .touchContent(1f)
            .padding(vertical = 4.dp)
            .testTag("side_session_id")
            .onLine(rememberLineSlot(MonoStyle)),
    )
    f.preset?.let { Line(stringResource(R.string.side_preset, it), Modifier.testTag("side_preset")) }
    FlowRow {
        on.rename?.let {
            TextButton(onClick = { renaming = true }, modifier = Modifier.testTag("side_rename")) { Text(stringResource(R.string.rename)) }
        }
        TextButton(onClick = { on.export(id) }, modifier = Modifier.testTag("side_export")) { Text(stringResource(R.string.export_menu)) }
        on.presets?.let { open ->
            TextButton(onClick = open, modifier = Modifier.testTag("side_presets")) { Text(stringResource(R.string.preset_switch_entry)) }
        }
    }
    val rename = on.rename
    if (renaming && rename != null) {
        RenameDialog(f.title, onDone = { how ->
            renaming = false
            rename(id, how)
        }, onDismiss = { renaming = false })
    }
}

/**
 * 工作区：工作目录照斜杠折行（终端 `wrap_path`）；下面「更换工作目录」（是在新的目录里开一个新会话，只有空会话能换，说过话的灰着、
 * 下面写和加号菜单里同一句原因），
 * 没有文件权限时「允许访问所有文件」和一句说明（原来「这个会话」面板、输入框「＋」菜单里的同一套）。
 */
@Composable
internal fun WorkspacePart(f: SideFacts, canChangeDir: Boolean, noFileAccess: Boolean, on: SideActions) {
    val c = LocalLm.current
    Title(stringResource(R.string.side_cwd))
    Line(SideLists.breakable(f.cwd), Modifier.testTag("side_cwd"))
    TextButton(onClick = on.pickDir, enabled = canChangeDir, modifier = Modifier.testTag("change_work_dir")) {
        Text(stringResource(R.string.attach_change_dir))
    }
    if (!canChangeDir) Line(stringResource(R.string.attach_change_dir_locked), Modifier.padding(start = 12.dp).testTag("change_work_dir_locked"))
    if (noFileAccess) {
        TextButton(onClick = on.grantFiles, modifier = Modifier.testTag("grant_files_entry")) { Text(stringResource(R.string.files_grant_all)) }
        Text(stringResource(R.string.private_only), color = c.warn, style = SmallStyle, modifier = Modifier.padding(start = 12.dp))
    }
}

/** 上下文用了多少、窗口多大（token 的短写法，几成带一位小数），一根进度条（压缩线标在上面），压缩过的「压缩 N 次」。 */
internal fun hasContext(f: SideFacts): Boolean = contextUsed(f).let { it != null && it > 0 }

private fun contextUsed(f: SideFacts): Long? = f.sessionUsage?.context?.used ?: f.usage?.used

@Composable
internal fun ContextPart(f: SideFacts) {
    val c = LocalLm.current
    val ctx = f.sessionUsage?.context
    val used = contextUsed(f) ?: return
    val window = (ctx?.window ?: f.usage?.size)?.takeIf { it > 0 }
    Title(stringResource(R.string.context))
    Line(
        if (window != null) stringResource(R.string.side_context_value, Format.tokens(used), Format.tokens(window), SideNumbers.percentTenths(used, window)) else Format.tokens(used),
        Modifier.testTag("context_value"),
        color = if (f.stuck) c.error else c.dim,
    )
    if (window != null) {
        ContextBar(used, window, ctx?.compactionLine, fill = if (f.stuck) c.error else c.accent, track = c.faint.copy(alpha = 0.25f), mark = c.dim)
    }
    f.sessionUsage?.compactions?.takeIf { it > 0 }?.let { Line(stringResource(R.string.side_compactions, it.toInt())) }
}

/** 用量有没有可写的：累计的 token 不是 0，或者（旧的核心）有花费。 */
internal fun hasUsage(f: SideFacts): Boolean {
    val ext = f.sessionUsage ?: return f.usage?.cost?.amount?.let { it > 0 } == true
    return (ext.total ?: 0) > 0 || ext.cost != null
}

/** 用量：共多少、输入输出、缓存命中率、缓存断了几次，最后花了多少（没有价格的不写）。 */
@Composable
internal fun UsagePart(f: SideFacts) {
    Title(stringResource(R.string.usage))
    val ext = f.sessionUsage
    if (ext == null) {
        // 旧的核心只报花费
        f.usage?.cost?.takeIf { it.amount > 0 }?.let { Line(stringResource(R.string.spent, Format.money(it.amount, it.currency))) }
        return
    }
    ext.total?.takeIf { it > 0 }?.let { Line(stringResource(R.string.side_total, Format.tokens(it))) }
    if (ext.input != null && ext.output != null) Line(stringResource(R.string.side_split, Format.tokens(ext.input), Format.tokens(ext.output)))
    if (ext.input != null && ext.cacheRead != null) Line(stringResource(R.string.side_hit, SideNumbers.hitRate(ext.cacheRead, ext.input)))
    ext.cacheBreaks?.takeIf { it > 0 }?.let { Line(stringResource(R.string.side_breaks, it.toInt())) }
    ext.cost?.let { Line(stringResource(R.string.spent, it), Modifier.testTag("side_cost")) }
}

/** 一段的小标题：强调色、不加粗（终端 `theme::side_title`），同原来「这个会话」面板的小标题。 */
@Composable
internal fun Title(text: String) {
    Text(text, color = LocalLm.current.accent, style = SmallStyle, maxLines = 1, modifier = Modifier.padding(top = 20.dp, bottom = 4.dp).onLine(rememberLineSlot(SmallStyle)))
}

/** 一段里的一行字：暗色，放不下折行。 */
@Composable
internal fun Line(text: String, modifier: Modifier = Modifier, color: androidx.compose.ui.graphics.Color = LocalLm.current.dim) {
    Text(text, color = color, style = SmallStyle, modifier = modifier.heightIn(min = 20.dp).padding(vertical = 1.dp))
}

/** 状态面板里能做的事（[StatusSheet] 照 App、对话页给的接上）。 */
class SideActions(
    val rename: ((sessionId: String, how: io.github.miyu_agent.litemiyu.engine.Retitle) -> Unit)?,
    val export: (sessionId: String) -> Unit,
    val copyId: (sessionId: String) -> Unit,
    val pickDir: () -> Unit,
    val grantFiles: () -> Unit,
    /** 「切换预设」（核心能在会话里换预设时才有）：开换预设的面板。 */
    val presets: (() -> Unit)? = null,
)
