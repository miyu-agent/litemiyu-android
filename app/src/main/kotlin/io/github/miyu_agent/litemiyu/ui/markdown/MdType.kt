package io.github.miyu_agent.litemiyu.ui.markdown

import androidx.compose.runtime.Immutable
import androidx.compose.ui.text.font.FontWeight

/**
 * 正文（AI 的回答、思考的全文、子代理的对话）排版的一整套值（docs/02 第四节「正文的排版」，帮手九十一）。换一套只改 [MdType.current]。
 *
 * 规矩：行高一律写成字号的倍数（[bodyLine]），一套对各种文字都用同一个倍数：要容得下汉字、假名的满格和拉丁字母带上下符号
 * （越南语、法语）的高度；不按文字种类分开调（一段里中英文混排时只能有一个行高，分开调的两套放在一起不搭）。段和段之间
 * （[gap]）不小于半个行高。标题上面的空比下面大。
 */
@Immutable
class MdType(
    /** 这一套叫什么（截图、笔记里认）。 */
    val name: String,
    /** 正文的字号（sp）。 */
    val bodySp: Float,
    /** 正文的行高是字号的几倍。 */
    val bodyLine: Float,
    /** 段和段（列表、代码块、表格、引用）之间空多少（dp）。 */
    val gap: Float,
    /** 一、二、三、四级标题（五、六级同四级）。 */
    val heads: List<Head>,
    /** 标题的行高是标题字号的几倍。 */
    val headLine: Float,
    /** 列表里项和项之间（dp）。 */
    val listGap: Float,
    /** 列表的记号（圆点、编号）那一格最窄多宽（dp，含记号和字之间的空）。 */
    val markWidth: Float,
    /** 代码块的字号（sp）、行高倍数、左右和上下的内边距（dp）。 */
    val codeSp: Float,
    val codeLine: Float,
    val codePadH: Float,
    val codePadV: Float,
    /** 表格的字号（sp）、行高倍数、格子左右和上下的内边距（dp）。 */
    val tableSp: Float,
    val tableLineHeight: Float,
    val cellPadH: Float,
    val cellPadV: Float,
    /** 行内代码的字号是正文的几倍。 */
    val inlineCodeEm: Float,
    /** 粗体（**…**）的字重。 */
    val bold: FontWeight,
    /** 引用里块和块之间（dp）。 */
    val quoteGap: Float,
    /** 代码块、表格、引用上下比段落多空多少（dp，每一边）。 */
    val blockExtra: Float,
    /** 表格的线：画不画竖线、线多粗（dp）、颜色是淡色的几成（0..1）。 */
    val tableVLines: Boolean,
    val tableRule: Float,
    val tableRuleAlpha: Float,
    /** 表头：底下垫不垫一层淡底、字用不用强调色、字重。 */
    val tableHeadBg: Boolean,
    val tableHeadAccent: Boolean,
    val tableHeadWeight: FontWeight,
    /** 引用左边那条竖线多粗（dp）、竖线和字之间（dp）。 */
    val quoteBar: Float,
    val quotePad: Float,
) {
    /** 一级标题：字号是正文的几倍、上面（和上一块之间一共）空多少、下面空多少（dp）、字重。 */
    @Immutable
    class Head(val scale: Float, val top: Float, val bottom: Float, val weight: FontWeight)

    fun head(level: Int): Head = heads[(level - 1).coerceIn(0, heads.lastIndex)]

    companion object {
        /** 改之前的样子（2026-12-05 以前）：正文 15sp、行高 23sp，段距 12dp。只在 debug 包里截图对比时用。 */
        val Before = MdType(
            name = "before",
            bodySp = 15f, bodyLine = 23f / 15f, gap = 12f,
            heads = listOf(
                Head(1.5f, 26f, 12f, FontWeight.Bold),
                Head(1.3f, 24f, 10f, FontWeight.Bold),
                Head(1.15f, 20f, 8f, FontWeight.Bold),
                Head(1f, 20f, 8f, FontWeight.SemiBold),
            ),
            headLine = 1.4f, listGap = 4f, markWidth = 28f,
            codeSp = 13f, codeLine = 18f / 13f, codePadH = 12f, codePadV = 10f,
            tableSp = 15f, tableLineHeight = 23f / 15f, cellPadH = 10f, cellPadV = 6f,
            inlineCodeEm = 0.9f, bold = FontWeight.Bold, quoteGap = 8f,
            blockExtra = 2f, tableVLines = true, tableRule = 1f, tableRuleAlpha = 1f,
            tableHeadBg = false, tableHeadAccent = true, tableHeadWeight = FontWeight.Bold, quoteBar = 3f, quotePad = 12f,
        )

        /**
         * 甲：照 miyu-web 的比例（`styles/chat.css` `.assistant-content`、`styles/markdown.css`）：行高 1.72、段距 0.8em、
         * 标题 1.36/1.22/1.06 倍、上面 1.9/1.8/1.3em、下面 0.6em，粗体 600，列表缩进 20、项间 3，代码 12/14、行高 1.7，表格 13/14、
         * 格子 14×7、只有横线、表头垫淡底，引用的竖线 2。字号照手机的 15sp 乘这些比例。
         */
        val A = MdType(
            name = "A",
            bodySp = 15f, bodyLine = 1.72f, gap = 12f,
            heads = listOf(
                Head(1.36f, 39f, 12f, FontWeight.SemiBold),
                Head(1.22f, 33f, 11f, FontWeight.SemiBold),
                Head(1.06f, 21f, 10f, FontWeight.SemiBold),
                Head(1f, 18f, 9f, FontWeight.SemiBold),
            ),
            headLine = 1.33f, listGap = 3f, markWidth = 20f,
            codeSp = 12.9f, codeLine = 1.7f, codePadH = 16f, codePadV = 12f,
            tableSp = 13.9f, tableLineHeight = 1.72f, cellPadH = 14f, cellPadV = 7f,
            inlineCodeEm = 0.86f, bold = FontWeight.SemiBold, quoteGap = 10f,
            blockExtra = 0f, tableVLines = false, tableRule = 1f, tableRuleAlpha = 0.7f,
            tableHeadBg = true, tableHeadAccent = false, tableHeadWeight = FontWeight.SemiBold, quoteBar = 2f, quotePad = 13f,
        )

        /**
         * 乙：手机上最好读的（推荐）：行高 5/3 倍（15sp 的字 25sp），汉字、假名、带上下符号的拉丁字母都不挤；段距 14dp（过半个行高，
         * 段和段分得开又不散）；标题照第七节第 2 条的 1.5/1.3/1.15 倍，行高 1.3，上面空得比下面多两倍，和上一段拉开、贴着自己的下文；
         * 粗体 600；
         * 代码块 13sp、行高 1.5；表格 14sp、行高 1.5，只画横线（0.5dp、淡色），表头垫一层淡底、正文色 600，格子 12×8dp；
         * 代码块、表格、引用和上下正文之间比段距多 4dp。
         */
        val B = MdType(
            name = "B",
            bodySp = 15f, bodyLine = 25f / 15f, gap = 14f,
            heads = listOf(
                Head(1.5f, 30f, 10f, FontWeight.Bold),
                Head(1.3f, 26f, 8f, FontWeight.Bold),
                Head(1.15f, 20f, 6f, FontWeight.Bold),
                Head(1f, 16f, 4f, FontWeight.SemiBold),
            ),
            headLine = 1.3f, listGap = 6f, markWidth = 24f,
            codeSp = 13f, codeLine = 1.5f, codePadH = 14f, codePadV = 12f,
            tableSp = 14f, tableLineHeight = 1.5f, cellPadH = 12f, cellPadV = 8f,
            inlineCodeEm = 0.88f, bold = FontWeight.SemiBold, quoteGap = 10f,
            blockExtra = 4f, tableVLines = false, tableRule = 0.5f, tableRuleAlpha = 0.8f,
            tableHeadBg = true, tableHeadAccent = false, tableHeadWeight = FontWeight.SemiBold, quoteBar = 3f, quotePad = 12f,
        )

        /** 丙：比乙再松一点：行高 1.8 倍、段距 16dp、列表项间 8dp，标题、代码、表格（格子 14×9dp）跟着放宽，代码块、表格、引用上下多 6dp。 */
        val C = MdType(
            name = "C",
            bodySp = 15f, bodyLine = 1.8f, gap = 16f,
            heads = listOf(
                Head(1.5f, 34f, 12f, FontWeight.Bold),
                Head(1.3f, 30f, 10f, FontWeight.Bold),
                Head(1.15f, 22f, 8f, FontWeight.Bold),
                Head(1f, 18f, 6f, FontWeight.SemiBold),
            ),
            headLine = 1.3f, listGap = 8f, markWidth = 24f,
            codeSp = 13f, codeLine = 1.6f, codePadH = 16f, codePadV = 14f,
            tableSp = 14f, tableLineHeight = 1.55f, cellPadH = 14f, cellPadV = 9f,
            inlineCodeEm = 0.88f, bold = FontWeight.SemiBold, quoteGap = 12f,
            blockExtra = 6f, tableVLines = false, tableRule = 0.5f, tableRuleAlpha = 0.8f,
            tableHeadBg = true, tableHeadAccent = false, tableHeadWeight = FontWeight.SemiBold, quoteBar = 3f, quotePad = 14f,
        )

        /** 用哪一套：这里一处换（默认乙）。debug 包里截图对比时可以临时换：见 [pick]。 */
        val current: MdType by lazy { pick(debugChoice()) }

        /**
         * debug 包里截图对比用（同 TlLook 的做法）：`adb shell setprop log.tag.LmTypo <级别>`，重开应用。VERBOSE 丙、DEBUG 甲、
         * WARN 改之前的样子，没设（默认 INFO）乙。release 包一律乙。
         */
        internal fun pick(choice: Char): MdType = when (choice) {
            'A' -> A
            'C' -> C
            '0' -> Before
            else -> B
        }

        private fun debugChoice(): Char {
            if (!io.github.miyu_agent.litemiyu.BuildConfig.DEBUG) return 'B'
            val tag = "LmTypo"
            return when {
                android.util.Log.isLoggable(tag, android.util.Log.VERBOSE) -> 'C'
                android.util.Log.isLoggable(tag, android.util.Log.DEBUG) -> 'A'
                !android.util.Log.isLoggable(tag, android.util.Log.INFO) -> '0'
                else -> 'B'
            }
        }
    }
}
