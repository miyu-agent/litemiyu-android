package io.github.miyu_agent.litemiyu.ui.side

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.ui.LmIcons
import io.github.miyu_agent.litemiyu.ui.chat.Tl
import io.github.miyu_agent.litemiyu.ui.chat.reducedMotion
import io.github.miyu_agent.litemiyu.ui.onLine
import io.github.miyu_agent.litemiyu.ui.rememberLineSlot
import io.github.miyu_agent.litemiyu.ui.theme.LocalDark
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm

// 右侧边栏一张卡的外壳（miyu-web 仪表盘 `cards.js` 和 `style.css` 的 `.dash-card`、`.dash-head`）：白卡片（比侧边栏的底亮一档）、圆角 12、
// 一圈淡的细边加一点影；头一行钉在卡片顶上（标题 13 600、暗字计数、右边的按钮）；正文最多露 [maxRows] 行，多的在卡里滚。尺寸照 miyu-web
// 的比例，只把一行从 30 加到手指点得着的 44dp（docs/02 第十八节）。

/** 一行多高（miyu-web 30px；手机上能点的行至少 44dp）。 */
internal val CardRow = 44.dp

/** 卡片里的字（miyu-web 13px）。 */
internal val CardText = TextStyle(fontSize = 13.sp, lineHeight = 18.sp)

/** 头一行的暗字、收起来的那几行（miyu-web 12px）。 */
internal val CardSmall = TextStyle(fontSize = 12.sp, lineHeight = 16.sp)

/** 卡片的底（miyu-web `surface_1`：浅色是白的，深色比侧边栏的底亮一档）。 */
@Composable
internal fun cardColor(): Color = if (LocalDark.current) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.surfaceContainerLowest

/**
 * 一张卡：[shown] 为假时整张收起（出现、消失照展开的缓动：高度长出来、收回去，带淡入淡出）。[folded] 不是 null 的标题能点，点了收起、展开正文
 * （头一行留着，标题后面一个箭头，收着的转向右；[onFold]）。[head] 是标题后面的暗字和右边的东西（右边的放在 `Spacer(weight)` 后面）。
 */
@Composable
internal fun SideCardShell(
    shown: Boolean,
    title: String,
    tag: String,
    maxRows: Int,
    folded: Boolean?,
    onFold: () -> Unit,
    head: @Composable RowScope.() -> Unit,
    body: @Composable ColumnScope.() -> Unit,
) {
    val ms = if (reducedMotion()) 0 else Tl.FOLD_MS
    AnimatedVisibility(
        shown,
        enter = expandVertically(tween(ms, easing = Tl.Ease), expandFrom = Alignment.Top) + fadeIn(tween(ms, easing = Tl.Ease)),
        exit = shrinkVertically(tween(ms, easing = Tl.Ease), shrinkTowards = Alignment.Top) + fadeOut(tween(ms, easing = Tl.Ease)),
    ) {
        val shape = RoundedCornerShape(12.dp)
        val c = LocalLm.current
        Column(
            Modifier
                .fillMaxWidth()
                .padding(start = 10.dp, end = 10.dp, bottom = 10.dp)
                .shadow(1.dp, shape)
                .clip(shape)
                .background(cardColor())
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f), shape)
                .testTag(tag),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth().heightIn(min = CardRow).padding(start = 12.dp, end = 4.dp),
            ) {
                val foldable = folded != null
                val label = stringResource(if (folded == true) R.string.side_expand else R.string.side_collapse)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = if (foldable) {
                        Modifier
                            .heightIn(min = CardRow)
                            .clickable(role = Role.Button, onClickLabel = label, onClick = onFold)
                            .semantics { stateDescription = label }
                            .testTag("${tag}_title")
                    } else Modifier,
                ) {
                    val titleStyle = CardText.copy(fontWeight = FontWeight.SemiBold)
                    Text(title, color = c.text, style = titleStyle, maxLines = 1, modifier = Modifier.onLine(rememberLineSlot(titleStyle)))
                    if (foldable) {
                        // 收着的一直露、转向右（miyu-web 触屏上一直露）
                        val turn by animateFloatAsState(if (folded == true) -90f else 0f, tween(if (reducedMotion()) 0 else Tl.STEP_MS, easing = Tl.Ease), label = "card-chevron")
                        Spacer(Modifier.width(2.dp))
                        Icon(LmIcons.ChevronDown, null, tint = c.faint, modifier = Modifier.size(14.dp).rotate(turn))
                    }
                }
                head()
            }
            AnimatedVisibility(
                folded != true,
                enter = expandVertically(tween(ms, easing = Tl.Ease), expandFrom = Alignment.Top) + fadeIn(tween(ms, easing = Tl.Ease)),
                exit = shrinkVertically(tween(ms, easing = Tl.Ease), shrinkTowards = Alignment.Top) + fadeOut(tween(ms, easing = Tl.Ease)),
            ) {
                // 最多露 maxRows 行，多的在卡里滚（头一行钉着，miyu-web `--card-rows`）；行数变了高度缓着变，不一下子跳
                Box(Modifier.fillMaxWidth().heightIn(max = CardRow * maxRows + 6.dp)) {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState())
                            .animateContentSize(tween(ms, easing = Tl.Ease))
                            .padding(bottom = 6.dp),
                        content = body,
                    )
                }
            }
        }
    }
}

/** 头一行标题后面的暗字（「2 个运行中」「3 个文件」）：占着标题和右边的东西之间剩下的宽，挤的时候先截它（miyu-web `.dash-count`）。 */
@Composable
internal fun RowScope.CardCount(text: String, color: Color = LocalLm.current.faint, tag: String? = null) {
    Text(
        text,
        color = color,
        style = CardSmall,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.weight(1f).onLine(rememberLineSlot(CardSmall)).let { if (tag != null) it.testTag(tag) else it },
    )
}

/**
 * 收起来的、展开了的那一行（miyu-web `foldRow`：「(N)」「收起」「✓ 已完成（N）」）：小图标加暗字，点了展开、收回。[icon] 那一格的颜色 [tint]。
 * [lines] 是挂在树里那一层的连线（[treeLines]，miyu-web 这两种行也画）。
 */
@Composable
internal fun FoldRow(text: String, icon: @Composable () -> Unit, tag: String, indent: Dp = 0.dp, lines: Modifier = Modifier, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = CardRow)
            .then(lines)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(start = 12.dp + indent, end = 10.dp)
            .testTag(tag),
    ) {
        Box(Modifier.size(16.dp), contentAlignment = Alignment.Center) { icon() }
        Text(text, color = LocalLm.current.faint, style = CardSmall, maxLines = 1, modifier = Modifier.onLine(rememberLineSlot(CardSmall)))
    }
}
