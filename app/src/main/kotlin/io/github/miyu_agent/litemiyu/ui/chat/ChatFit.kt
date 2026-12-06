package io.github.miyu_agent.litemiyu.ui.chat

import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.miyu_agent.litemiyu.ui.markdown.MdType

/**
 * 矮窗口里对话页怎么让（docs/02 第二十八节第 1 条）：消息列表和输入框上面那一叠（提示、运行状态行、子代理的行、排着的话、附件区）
 * 共用输入框以上那一块的高。列表至少留 [LIST_MIN_LINES] 行正文的高（正文的行高照 [MdType]、跟着系统的字体缩放），那一叠最多用剩下的，
 * 再多就在它自己的范围里滚。
 */
object ChatFit {
    /**
     * 对话那一列（正文、输入区、输入框上面那一叠）最宽多少，再宽居中（docs/02 第二十八节第 5 条）：照 miyu-web 对话那一列出厂的宽
     * （`chat-width.js` 的 `DEFAULT_WIDTH`，`.timeline`、`.composer-dock` 都是 `min(100%, var(--chat-w, 980px))`）。手机横屏（约 800dp）
     * 用不到这个上限，平板横屏、折叠屏展开、桌面模式的大窗口里才用到。
     */
    val COLUMN_MAX: Dp = 980.dp

    /** 三行：横屏键盘开着时看得见正在回答的最后两三行，又不至于让那一叠滚得太早（竖屏的手机上那一叠从来到不了这个上限）。 */
    const val LIST_MIN_LINES = 3

    /** 列表至少留的高（像素换成 dp 照 [density]，字体缩放在 [Density.fontScale] 里）。 */
    fun listMin(density: Density): Dp = with(density) { (MdType.current.bodySp * MdType.current.bodyLine * LIST_MIN_LINES).sp.toDp() }

    /** 输入框以上那一块高 [region] 时，那一叠最多能用的高。 */
    fun stackMax(region: Dp, density: Density): Dp = (region - listMin(density)).coerceAtLeast(0.dp)
}
