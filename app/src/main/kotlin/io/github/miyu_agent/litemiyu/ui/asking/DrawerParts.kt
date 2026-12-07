package io.github.miyu_agent.litemiyu.ui.asking

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.miyu_agent.litemiyu.ui.WindowFit
import io.github.miyu_agent.litemiyu.ui.chat.USAGE_LINE
import io.github.miyu_agent.litemiyu.ui.LmIcons
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm
import io.github.miyu_agent.litemiyu.ui.theme.Mono

/**
 * 抽屉的几样共用的部件（照 miyu-web `packages/asking/style.css`，手机上的换算：选项一行至少 48dp，编号的小方块 22dp）。
 * 颜色只用主题里已有的角色：抽屉的底和输入框同一个容器色，选中的淡底是强调色的 14%。
 */
internal object AskLook {
    val Question = TextStyle(fontSize = 16.sp, lineHeight = 23.sp, fontWeight = FontWeight.SemiBold)
    val Label = TextStyle(fontSize = 15.sp, lineHeight = 21.sp, fontWeight = FontWeight.Medium)
    val Desc = TextStyle(fontSize = 13.sp, lineHeight = 18.sp)
    val Small = TextStyle(fontSize = 13.sp, lineHeight = 18.sp)
    val Num = TextStyle(fontFamily = Mono, fontSize = 12.sp, lineHeight = 14.sp)
    val Code = TextStyle(fontFamily = Mono, fontSize = 13.sp, lineHeight = 19.sp)
    val Shape = RoundedCornerShape(20.dp)
    val RowShape = RoundedCornerShape(10.dp)

    /** 抽屉最高占屏幕的多少（miyu-web `max_vh` 出厂 60%；手机竖屏上一半左右，键盘弹出来时照剩下的高度）。 */
    const val MAX_SHARE = 0.5f
    const val MAX_SHARE_WITH_KEYBOARD = 0.6f
    const val MAX_SHARE_SHORT = 0.6f

    /** 钉着的问题最多占抽屉最高的多少，再高就跟着选项一起滚。 */
    const val HEAD_SHARE = 0.35f
}

/** 选中的淡底（miyu-web `--accent-soft`）。 */
@Composable
internal fun accentSoft(): Color = LocalLm.current.accent.copy(alpha = 0.14f)

/**
 * 抽屉的框：和输入框同一个容器色、大圆角；[top] 钉在上面（几道题时的「第几题」），[head] 接着钉在下面（问题：终端放不下时钉着问题），
 * [foot] 钉在下面（取消、提交），中间的 [body] 自己滚。
 * 最高约屏幕的一半；键盘弹出来时照剩下的高度的六成，正在打字的那一行和抽屉都看得见；不超过没有键盘时的（[DrawerHeight]）。
 */
@Composable
internal fun DrawerFrame(
    modifier: Modifier = Modifier,
    top: (@Composable () -> Unit)? = null,
    head: (@Composable () -> Unit)? = null,
    foot: @Composable RowScope.() -> Unit,
    compact: Boolean = false,
    body: @Composable ColumnScope.() -> Unit,
) {
    val screen = LocalConfiguration.current.screenHeightDp
    val keyboard = with(LocalDensity.current) { WindowInsets.ime.getBottom(this).toDp().value }
    // 矮窗口（横屏、分屏）里抽屉最高六成，问题跟着选项滚，输入框下面那一行用量让出来（docs/02 第二十八节第 2、6 条）
    val share = if (WindowFit.short()) AskLook.MAX_SHARE_SHORT else AskLook.MAX_SHARE
    // 矮窗口里用量那一行让出来的高也给抽屉（[io.github.miyu_agent.litemiyu.ui.chat.UsageYield]）；有键盘时这一行同样让着，所以两种都加，键盘收放时上限连续（[DrawerHeight]）
    val yielded = if (WindowFit.short()) USAGE_LINE.value else 0f
    val max = DrawerHeight.max(screen.toFloat(), keyboard, share, AskLook.MAX_SHARE_WITH_KEYBOARD) + yielded
    // 钉在上面的问题不超过抽屉的 [AskLook.HEAD_SHARE]：长的问题（横屏、分屏里抽屉矮）跟着选项一起滚，选项不被挤没（docs/02 第二十八节第 2 条）。
    // 问题在哪一处排都是同样的宽，量到的高不会因为挪了地方变，不来回跳
    var headPx by remember { mutableIntStateOf(0) }
    // 矮窗口里抽屉只有一百多 dp：问题钉在上面最多两行、在自己的两行里滚（[QuestionHead]），选项用剩下的高自己滚（docs/02 第二十八节第 2 条）；
    // 平常（不矮）问题超过抽屉最高的 35% 才跟着选项一起滚
    val short = WindowFit.short()
    val headScrolls = head != null && !short && headPx > with(LocalDensity.current) { (max.coerceAtLeast(160f) * AskLook.HEAD_SHARE).dp.toPx() }
    val measuredHead: @Composable () -> Unit = {
        Box(Modifier.onSizeChanged { headPx = it.height }) { head?.invoke() }
    }
    Column(
        modifier
            .fillMaxWidth()
            .padding(start = 8.dp, end = 8.dp, top = if (short) 4.dp else 8.dp)
            .clip(AskLook.Shape)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .heightIn(max = max.coerceAtLeast(160f).dp)
            .padding(start = 10.dp, end = 10.dp, top = if (compact) 6.dp else if (short) 4.dp else 12.dp)
            .testTag("asking"),
    ) {
        if (!compact) {
            top?.invoke()
            if (!headScrolls) measuredHead()
        }
        Column(
            Modifier
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState())
                .testTag("asking_body"),
        ) {
            if (headScrolls && !compact) measuredHead()
            body()
        }
        // 矮窗口里键盘开着、正在写字时（[compact]）只留写字的那一格，保存的按钮在那一格里（[EditBox] 的 trailing），这一排不画
        if (compact) {
            Spacer(Modifier.height(6.dp))
        } else {
            Row(
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = if (short) 48.dp else 52.dp),
                content = foot,
            )
        }
    }
}

/** 一个选项：左边编号的小方块（或勾选框），右边标题、暗色的说明；[selected] 的淡底。 */
@Composable
internal fun OptionRow(
    tag: String,
    selected: Boolean,
    onClick: (() -> Unit)?,
    mark: @Composable () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    Row(
        verticalAlignment = Alignment.Top,
        modifier = Modifier
            .fillMaxWidth()
            .clip(AskLook.RowShape)
            .background(if (selected) accentSoft() else Color.Transparent)
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .heightIn(min = 48.dp)
            .padding(horizontal = 8.dp, vertical = 11.dp)
            .testTag(tag),
    ) {
        mark()
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f), content = content)
    }
}

/** 编号的小方块：选中的强调色底。 */
@Composable
internal fun NumBox(n: Int, on: Boolean) {
    val c = LocalLm.current
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(22.dp)
            .background(if (on) c.accent else MaterialTheme.colorScheme.surfaceContainerHighest, RoundedCornerShape(6.dp)),
    ) {
        Text("$n", style = AskLook.Num, color = if (on) MaterialTheme.colorScheme.onPrimary else c.faint)
    }
}

/** 能多选的勾选框：勾上的强调色底、白勾。 */
@Composable
internal fun CheckBox(on: Boolean) {
    val c = LocalLm.current
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(22.dp)
            .background(if (on) c.accent else Color.Transparent, RoundedCornerShape(6.dp))
            .then(if (on) Modifier else Modifier.border(1.5.dp, c.faint, RoundedCornerShape(6.dp))),
    ) {
        if (on) Icon(LmIcons.Check, null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(15.dp))
    }
}

/** 选项的标题：放不下折行；推荐的后面一个小标记。 */
@Composable
internal fun OptionLabel(text: String, recommended: String?, color: Color = LocalLm.current.text) {
    Row(verticalAlignment = Alignment.Top) {
        Text(text, style = AskLook.Label, color = color, modifier = Modifier.weight(1f, fill = false))
        if (recommended != null) {
            Spacer(Modifier.width(8.dp))
            Text(
                recommended,
                style = TextStyle(fontSize = 11.sp, lineHeight = 15.sp, fontWeight = FontWeight.Medium),
                color = LocalLm.current.accent,
                maxLines = 1,
                modifier = Modifier
                    .padding(top = 2.dp)
                    .background(accentSoft(), RoundedCornerShape(6.dp))
                    .padding(horizontal = 6.dp, vertical = 1.dp),
            )
        }
    }
}

/** 一段等宽的字（命令、选项的文字画）：横着能滚，太高的竖着也能滚。 */
@Composable
internal fun CodeBlock(text: String, color: Color, maxHeight: Int, tag: String) {
    Box(
        Modifier
            .fillMaxWidth()
            .heightIn(max = maxHeight.dp)
            .background(MaterialTheme.colorScheme.surfaceContainerHighest, RoundedCornerShape(10.dp))
            .verticalScroll(rememberScrollState())
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 9.dp)
            .testTag(tag),
    ) {
        Text(text, style = AskLook.Code, color = color, softWrap = false)
    }
}

/** 右下的主按钮（提交、下一题、保存）：强调色的小药丸；点不了的淡下去。 */
@Composable
internal fun PrimaryButton(text: String, enabled: Boolean, tag: String, onClick: () -> Unit) {
    val c = LocalLm.current
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .heightIn(min = 48.dp)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 4.dp)
            .testTag(tag),
    ) {
        Text(
            text,
            style = TextStyle(fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium),
            color = MaterialTheme.colorScheme.onPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .alpha(if (enabled) 1f else 0.4f)
                .background(c.accent, RoundedCornerShape(18.dp))
                .padding(horizontal = 16.dp, vertical = 9.dp),
        )
    }
}

/** 「取消」：暗一档的字，触摸目标 48dp。 */
@Composable
internal fun QuietButton(text: String, tag: String, onClick: () -> Unit) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .heightIn(min = 48.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp)
            .testTag(tag),
    ) {
        Text(text, style = TextStyle(fontSize = 14.sp, lineHeight = 18.sp), color = LocalLm.current.dim)
    }
}
