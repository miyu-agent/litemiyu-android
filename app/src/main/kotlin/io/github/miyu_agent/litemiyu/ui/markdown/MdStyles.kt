package io.github.miyu_agent.litemiyu.ui.markdown

import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.miyu_agent.litemiyu.markdown.MdBlock

/** 界面上别处用的正文大小的字（设置、输入框、搜索框……）的字号（sp，跟随系统的字体缩放）。回答的正文用 [ReadStyle]（[MdType]）。 */
const val BODY_SP = 15f

/** 界面上别处用的正文大小的字：跟随系统的字体缩放（sp）。回答的正文不用它，用 [ReadStyle]。 */
val BodyStyle = TextStyle(fontSize = BODY_SP.sp, lineHeight = 23.sp)

/** 回答的正文（段落、列表、引用）：字号、行高照 [MdType.current]。 */
val ReadStyle: TextStyle by lazy { MdType.current.let { TextStyle(fontSize = it.bodySp.sp, lineHeight = (it.bodySp * it.bodyLine).sp) } }

/** 代码块的等宽字（[MdType.codeSp]、[MdType.codeLine]）。 */
val CodeStyle: TextStyle by lazy { MdType.current.let { MonoStyle.copy(fontSize = it.codeSp.sp, lineHeight = (it.codeSp * it.codeLine).sp) } }

/** 表格里的字（[MdType.tableSp]、[MdType.tableLineHeight]）。 */
val TableStyle: TextStyle by lazy { MdType.current.let { TextStyle(fontSize = it.tableSp.sp, lineHeight = (it.tableSp * it.tableLineHeight).sp) } }

/**
 * 标题的字（docs/02 第七节第 2 条、第四节「正文的排版」）：字号是正文的几倍照 [MdType.heads]，五、六级同四级。
 *
 * 字号一律写成 sp，从正文的字号乘出来。不能写成 em：`Text` 最外层样式的 em 在 Android 上乘的是画笔默认的 12 像素（不是正文的
 * 15sp），在密度 3 的手机上一级标题只有 15.6 像素、约 5dp，比正文小得多（第一版真机上的缺陷，见 h16 笔记）。
 */
fun headingStyle(level: Int, t: MdType = MdType.current): TextStyle {
    val h = t.head(level)
    val size = t.bodySp * h.scale
    return TextStyle(fontSize = size.sp, lineHeight = (size * t.headLine).sp, fontWeight = h.weight)
}

/**
 * 一块上下各留多少空（两块之间的空 = 上一块的下 + 下一块的上）：段落、列表上下各半个 [MdType.gap]，代码块、表格、引用再多
 * [MdType.blockExtra]；
 * 标题上面一共 [MdType.Head.top]、下面一共 [MdType.Head.bottom]（扣掉挨着的那一块的半个 gap）。
 */
fun blockSpacing(block: MdBlock, t: MdType = MdType.current): Pair<Dp, Dp> {
    val half = t.gap / 2
    return when (block) {
        is MdBlock.Heading -> t.head(block.level).let { (it.top - half).coerceAtLeast(0f).dp to (it.bottom - half).coerceAtLeast(0f).dp }
        is MdBlock.Code, is MdBlock.Table, is MdBlock.Quote -> (half + t.blockExtra).dp to (half + t.blockExtra).dp
        else -> half.dp to half.dp
    }
}
