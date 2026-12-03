package io.github.miyu_agent.litemiyu.ui.markdown

import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.miyu_agent.litemiyu.markdown.MdBlock

/** 正文的字号（sp，跟随系统的字体缩放）。 */
const val BODY_SP = 15f

/** 正文的字：跟随系统的字体缩放（sp）。 */
val BodyStyle = TextStyle(fontSize = BODY_SP.sp, lineHeight = 23.sp)

/**
 * 标题的字（docs/02 第七节第 2 条）：一级 1.5 倍、二级 1.3 倍、三级 1.15 倍，四级及以下和正文一样大、加粗。
 *
 * 字号一律写成 sp，从正文的字号乘出来。不能写成 em：`Text` 最外层样式的 em 在 Android 上乘的是画笔默认的 12 像素（不是正文的
 * 15sp），在密度 3 的手机上一级标题只有 15.6 像素、约 5dp，比正文小得多（第一版真机上的缺陷，见 h16 笔记）。
 */
fun headingStyle(level: Int): TextStyle {
    val scale = when (level) {
        1 -> 1.5f
        2 -> 1.3f
        3 -> 1.15f
        else -> 1f
    }
    val size = BODY_SP * scale
    return TextStyle(
        fontSize = size.sp,
        lineHeight = (size * 1.4f).sp,
        fontWeight = if (level <= 3) FontWeight.Bold else FontWeight.SemiBold,
    )
}

/** 一块上下各留多少空：标题上面的空比下面大，段落、列表、代码块之间照手机上阅读的习惯。 */
fun blockSpacing(block: MdBlock): Pair<Dp, Dp> = when (block) {
    is MdBlock.Heading -> when (block.level) {
        1 -> 20.dp to 6.dp
        2 -> 18.dp to 4.dp
        else -> 14.dp to 2.dp
    }
    is MdBlock.Code, is MdBlock.Table -> 8.dp to 8.dp
    MdBlock.Rule -> 6.dp to 6.dp
    else -> 6.dp to 6.dp
}
