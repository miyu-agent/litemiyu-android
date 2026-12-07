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
     * 对话那一列（正文、输入区、输入框上面那一叠）最宽多少，再宽居中（docs/02 第二十八节第 5 条）：正文一行最多约 [READ_CHARS] 个汉字
     * （拉丁字母约两倍，90 个上下）加两边各 [TEXT_INSET] 的留白，跟着系统的字体缩放。miyu-web 出厂 980px（14px 的字一行约 65 个汉字，
     * `chat-width.js`，桌面上人能拖），手机、平板上没有拖的那一下，照可读性收（帮手一百零五：980dp 在平板横屏上一行 62 个汉字、
     * 120 多个英文字母）。手机横屏（约 800dp）字体 1.0 时用到这个上限，平板、折叠屏展开、桌面模式的大窗口里居中。
     */
    fun columnMax(density: Density): Dp = with(density) { (MdType.current.bodySp * READ_CHARS).sp.toDp() } + TEXT_INSET * 2

    /** 一行最多约多少个汉字。 */
    const val READ_CHARS = 45

    /** 正文离那一列两边的留白（消息列表里每一行的 start、end）。 */
    val TEXT_INSET: Dp = 16.dp

    /** 三行：横屏键盘开着时看得见正在回答的最后两三行，又不至于让那一叠滚得太早（竖屏的手机上那一叠从来到不了这个上限）。 */
    const val LIST_MIN_LINES = 3

    /** 列表至少留的高（像素换成 dp 照 [density]，字体缩放在 [Density.fontScale] 里）。 */
    fun listMin(density: Density): Dp = with(density) { (MdType.current.bodySp * MdType.current.bodyLine * LIST_MIN_LINES).sp.toDp() }

    /**
     * 输入框以上那一块高 [region] 时，那一叠最多能用的高。矮窗口里贴了图、文件（[tray]）时，那一叠至少让到附件区一行小图那么高
     * （[TRAY_SHORT]，小图 48dp 加上面 8dp）：横屏键盘开着时输入框上面只剩四十来 dp，不留的话那一叠是 0，贴了图用户什么也看不到、
     * 只有发送键变亮。这时消息列表让给它（列表本来也只剩一行半）。
     */
    fun stackMax(region: Dp, density: Density, tray: Boolean = false): Dp = stackMax(region, listMin(density), tray)

    /** [stackMax] 的算法（纯函数，测试用）：列表要留的高 [listMin] 已经算好。 */
    internal fun stackMax(region: Dp, listMin: Dp, tray: Boolean): Dp {
        val base = (region - listMin).coerceAtLeast(0.dp)
        return if (tray) base.coerceAtLeast(minOf(region, TRAY_SHORT)) else base
    }

    /** 矮窗口里附件区一行小图的高（[io.github.miyu_agent.litemiyu.ui.media.AttachTray]：小图 48dp，上面 8dp）。 */
    val TRAY_SHORT: Dp = 56.dp

    /** 矮窗口里附件区缩略图的边长（[io.github.miyu_agent.litemiyu.ui.media.AttachTray] 的 `THUMB_SHORT`）。 */
    val THUMB_SHORT: Dp = 48.dp

    /** 附件区上面的留白（[TRAY_SHORT] 里小图以上的那一截）。 */
    val TRAY_PAD: Dp = 8.dp
}
