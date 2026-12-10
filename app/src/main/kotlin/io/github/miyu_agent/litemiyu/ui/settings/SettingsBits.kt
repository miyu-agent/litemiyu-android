package io.github.miyu_agent.litemiyu.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.miyu_agent.litemiyu.ui.onLine
import io.github.miyu_agent.litemiyu.ui.rememberLineSlot
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.engine.SettingsState
import io.github.miyu_agent.litemiyu.ui.LmIcons
import io.github.miyu_agent.litemiyu.ui.WindowFit
import io.github.miyu_agent.litemiyu.ui.chat.KeyboardYield
import io.github.miyu_agent.litemiyu.ui.chat.SmallStyle
import io.github.miyu_agent.litemiyu.ui.markdown.BodyStyle
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm

/**
 * 设置的一页：顶栏（返回、标题）和下面能滚的内容。和对话页同一套：背景、限宽 720dp 居中、顶栏 56dp、正文左右 16dp。
 * [scroll] 为假时内容自己管滚动（长列表用 LazyColumn）。返回键和顶栏的返回都走 [onBack]（有没保存的改动时页面自己先问）。
 * [backArrow] 为假时顶栏不画返回的箭头（前面没有页的，例如首次引导的「开始引导」），标题和正文左对齐；返回键照旧走 [onBack]。
 */
@Composable
fun SettingsPage(
    title: String,
    onBack: () -> Unit,
    scroll: Boolean = true,
    backArrow: Boolean = true,
    actions: @Composable () -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    val c = LocalLm.current
    BackHandler(onBack = onBack)
    Box(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .imePadding(),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(Modifier.widthIn(max = 720.dp).fillMaxSize()) {
            // 矮窗口里键盘开着时顶栏让出来（同对话页，docs/02 第二十八节第 7 条）：正在填的那一格才露得全；键盘收了回来，系统的返回键照旧
            KeyboardYield(WindowFit.short()) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().height(56.dp)) {
                if (backArrow) {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("back")) {
                        Icon(LmIcons.Back, stringResource(R.string.back), tint = c.text)
                    }
                } else {
                    Spacer(Modifier.width(16.dp))
                }
                // 页面的标题（供应商、模型的名字可能带表情、全角字）放进定死的格子（[onLine]），同对话页的顶栏（docs/02 第四节）
                val titleStyle = androidx.compose.material3.LocalTextStyle.current.merge(
                    androidx.compose.ui.text.TextStyle(fontSize = 17.sp, fontWeight = FontWeight.Medium),
                )
                Text(
                    title,
                    color = c.text,
                    style = titleStyle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).onLine(rememberLineSlot(titleStyle)),
                )
                actions()
            }
            }
            val body = Modifier.fillMaxWidth().weight(1f)
            Column(if (scroll) body.verticalScroll(rememberScrollState()) else body, content = content)
        }
    }
}

/**
 * 主菜单那样的一项：两行，名字和下面一行暗色的说明（照终端的设置菜单）。[below] 给了就画在名字下面，代替 [detail]。
 * [onClick] 是 null 时点不了（只能看）。
 */
@Composable
fun MenuRow(
    title: String,
    detail: String?,
    tag: String,
    onClick: (() -> Unit)?,
    below: (@Composable () -> Unit)? = null,
    /** 在筛的字：名字里对上的字换成强调色加粗（[io.github.miyu_agent.litemiyu.ui.marked]）。 */
    query: String = "",
    trailing: @Composable () -> Unit = {},
) {
    val c = LocalLm.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .testTag(tag)
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(io.github.miyu_agent.litemiyu.ui.marked(title, query), color = if (onClick != null || below != null) c.text else c.dim, style = BodyStyle, fontWeight = FontWeight.Medium)
            if (below != null) below() else if (!detail.isNullOrEmpty()) Text(detail, color = c.dim, style = SmallStyle)
        }
        trailing()
    }
}

/** 数量的说法（「1 个模型」「3 个模型」）。 */
@Composable
fun pluralText(id: Int, n: Int): String = pluralStringResource(id, n, n)

/** 一组的标题：强调色小字（同「这个会话」面板）。 */
@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        color = LocalLm.current.accent,
        style = SmallStyle,
        fontWeight = FontWeight.Medium,
        modifier = modifier.padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 4.dp),
    )
}

/** 一段说明：暗色小字。[inset] 为假时左右不留白（放在已经留了白的行里）。 */
@Composable
fun Hint(text: String, modifier: Modifier = Modifier, color: Color = LocalLm.current.dim, inset: Boolean = true) {
    Text(
        text,
        color = color,
        style = SmallStyle,
        modifier = if (inset) modifier.padding(horizontal = 16.dp, vertical = 4.dp) else modifier,
    )
}

/** 页面上方的一条提示（配置读不懂、核心不支持、出错）：[warn] 为真用警告色，否则用错误色；[color] 给了就用它。 */
@Composable
fun Banner(text: String, warn: Boolean = false, modifier: Modifier = Modifier, color: Color? = null) {
    val c = LocalLm.current
    Text(
        text,
        color = color ?: if (warn) c.warn else c.error,
        style = SmallStyle,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .background(c.panel, MaterialTheme.shapes.small)
            .padding(horizontal = 12.dp, vertical = 10.dp)
            .testTag("banner"),
    )
}

/**
 * 忙的时候的按钮：转圈，点不了。[light] 为真时是只有字的按钮（一排里次要的那个，docs/02 第四节「按钮的位置」第 2 条）；
 * [danger] 为真时字用错误色（删除这一家、删除模型这类收不回来的事，点了先问一句）。
 */
@Composable
fun BusyButton(
    text: String,
    busy: Boolean,
    enabled: Boolean,
    tag: String,
    modifier: Modifier = Modifier,
    light: Boolean = false,
    danger: Boolean = false,
    onClick: () -> Unit,
) {
    val m = modifier.heightIn(min = 48.dp).testTag(tag)
    val color = if (danger) ButtonDefaults.outlinedButtonColors(contentColor = LocalLm.current.error) else null
    val inside: @Composable RowScope.() -> Unit = {
        if (busy) {
            CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
            Spacer(Modifier.size(8.dp))
        }
        Text(text)
    }
    if (light) {
        TextButton(onClick = onClick, enabled = enabled && !busy, modifier = m, content = inside)
    } else {
        OutlinedButton(onClick = onClick, enabled = enabled && !busy, modifier = m, colors = color ?: ButtonDefaults.outlinedButtonColors(), content = inside)
    }
}

/**
 * 设置里跟在一段表单、一段内容后面的一排按钮：靠右，主要的放在最后（最右），次要的（取消、跳过）在它左边（docs/02 第四节「按钮的
 * 位置」第 2 条）。删除这类危险的不放进这一排，单独一排靠左。
 */
@Composable
fun ActionRow(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        content = content,
    )
}

/** 联网的操作在等时的「取消」：停下这一次（核心回「已取消」，已经写进配置的不撤回，列表重读一次）。 */
@Composable
fun CancelButton(onClick: () -> Unit) {
    TextButton(onClick = onClick, modifier = Modifier.heightIn(min = 48.dp).testTag("cancel_wait")) { Text(stringResource(R.string.cancel)) }
}

/** 一行转圈加一句话（正在取、正在载入）。 */
@Composable
fun Working(text: String, modifier: Modifier = Modifier) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
        CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(16.dp), color = LocalLm.current.accent)
        Spacer(Modifier.size(10.dp))
        Text(text, color = LocalLm.current.dim, style = BodyStyle)
    }
}

/**
 * 设置页能不能用：核心还没握手时显示「正在启动」，核心不带设置扩展时说明不支持（[content] 不画）；配置文件读不懂时上面
 * 显示原因，[content] 照画但拿到 readOnly = true（只能看）。
 */
@Composable
fun SettingsGate(state: SettingsState, content: @Composable (readOnly: Boolean) -> Unit) {
    when (state.supported) {
        null -> Working(stringResource(R.string.settings_waiting_core))
        false -> Banner(stringResource(R.string.settings_unsupported), warn = true)
        true -> {
            val broken = state.broken
            if (broken != null) Banner(stringResource(R.string.settings_broken, broken))
            content(broken != null)
        }
    }
}

/** 一个操作的结果：一行小字，成功用成功色，没成用错误色。 */
@Composable
fun Outcome(text: String, ok: Boolean, modifier: Modifier = Modifier) {
    val c = LocalLm.current
    Text(
        text,
        color = if (ok) c.good else c.error,
        style = SmallStyle,
        modifier = modifier.padding(horizontal = 16.dp, vertical = 6.dp).testTag(if (ok) "outcome_ok" else "outcome_failed"),
    )
}

/** 右边的「›」。 */
@Composable
fun Chevron() {
    Icon(LmIcons.Chevron, null, tint = LocalLm.current.faint, modifier = Modifier.size(20.dp))
}
