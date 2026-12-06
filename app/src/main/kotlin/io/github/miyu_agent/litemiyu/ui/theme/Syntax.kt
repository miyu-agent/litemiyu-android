package io.github.miyu_agent.litemiyu.ui.theme

import io.github.miyu_agent.litemiyu.markdown.code.Tok
import kotlin.math.min

/**
 * 代码着色的八种颜色（ARGB）：照 miyu-web 主题里的 `tok_*`（注释 c、运算符 o、关键字 k、字符串 s、数字和常量 n、函数 f、类型 t、
 * 键和属性 y；标点 p 就是代码的字色，不另给）。终端的 11 种照 miyu-web `resources/markdown.json` 的 `roles` 归进这八种（[ofTok]）。
 */
data class SyntaxRoles(
    val comment: Int,
    val operator: Int,
    val keyword: Int,
    val string: Int,
    val number: Int,
    val function: Int,
    val type: Int,
    val property: Int,
) {
    fun all(): IntArray = intArrayOf(comment, operator, keyword, string, number, function, type, property)

    /** 终端的种类用哪一个颜色（miyu-web 的归法：常量归数字、宏归函数、参数归键）；diff 的加删用 [Semantic] 的增删色。 */
    fun ofTok(tok: Int, sem: Semantic): Int = when (tok) {
        Tok.KEYWORD -> keyword
        Tok.FUNCTION, Tok.MACRO -> function
        Tok.STRING -> string
        Tok.NUMBER, Tok.CONSTANT -> number
        Tok.COMMENT -> comment
        Tok.TYPE -> type
        Tok.PROPERTY, Tok.PARAMETER -> property
        Tok.OPERATOR -> operator
        Tok.ADDED -> sem.added
        Tok.REMOVED -> sem.removed
        else -> error("没有这一种：$tok")
    }
}

/**
 * 代码着色的颜色从哪来（docs/02 第七节第 2 条）：
 * - 「简洁」照 miyu-web 默认主题（`src/lib/md3/design.js`）：浅色 One Light、深色 One Dark 的九种 `tok_*`。
 * - 「壁纸的颜色」照 miyu-web `src/lib/md3/index.js` 的 `themeOf`（和终端 `theme/md3.rs` 的 `overlay` 同一个算法）：注释、运算符
 *   从中性变体色板取同一色调的颜色；别的是有含义的颜色，色相往主色转一半、最多 15°（`harmonize`），彩度、色调照原色。
 * - 两种都再过一道对比度：在代码会出现的几种底色上（代码块、点开一步的底、差异的加删行）都要有 [MIN_CONTRAST]；不够的只把色调
 *   往远离底色的一边挪到够为止（色相、彩度不变），够的原样不动。miyu-web 浅色几种只有 4:1 左右，手机上太淡。
 */
object Syntax {
    /** 字对底色的最低对比度（WCAG 正文的 4.5:1）。 */
    const val MIN_CONTRAST = 4.5

    /** miyu-web 默认主题浅色的 tok_c、tok_o、tok_k、tok_s、tok_n、tok_f、tok_t、tok_y（One Light，注释压暗了一档）。 */
    private val LIGHT = SyntaxRoles(
        comment = 0xFF81828A.toInt(), operator = 0xFF017EB4.toInt(), keyword = 0xFFA626A4.toInt(), string = 0xFF3F8141.toInt(),
        number = 0xFF986801.toInt(), function = 0xFF3A6FE0.toInt(), type = 0xFFA07001.toInt(), property = 0xFFD3453B.toInt(),
    )

    /** 深色的（One Dark）。 */
    private val DARK = SyntaxRoles(
        comment = 0xFF7F848E.toInt(), operator = 0xFF56B6C2.toInt(), keyword = 0xFFC678DD.toInt(), string = 0xFF98C379.toInt(),
        number = 0xFFD19A66.toInt(), function = 0xFF61AFEF.toInt(), type = 0xFFE5C07B.toInt(), property = 0xFFE06C75.toInt(),
    )

    /** miyu-web 原样的那一套（还没过对比度；测试拿它比）。 */
    fun base(dark: Boolean): SyntaxRoles = if (dark) DARK else LIGHT

    /** 代码的字会落在哪几种底色上：代码块（surfaceContainer）、点开一步的细节（正文色 5% 叠在底色上）、差异的加删行（13%、12%）。 */
    fun backgrounds(r: Roles): IntArray {
        val panel = r.surfaceContainer
        return intArrayOf(
            panel,
            Simple.mix(r.onSurface, r.background, 0.05),
            Simple.mix(r.sem.added, panel, 0.13),
            Simple.mix(r.sem.removed, panel, 0.12),
        )
    }

    /** 「简洁」那一套的。 */
    fun simple(r: Roles, dark: Boolean): SyntaxRoles = readable(base(dark), backgrounds(r), dark)

    /** 从壁纸的种子 [seed] 生成的那一套的（[r] 是 [Schemes.fromSeed] 生成的）。 */
    fun generated(seed: Int, r: Roles, dark: Boolean): SyntaxRoles {
        val b = base(dark)
        val hue = Schemes.hueOf(seed)
        val nv = Schemes.neutralVariantChroma(seed)
        val gray = Tones.oklch(seed).c < Schemes.GRAY_CHROMA
        fun variant(c: Int) = Tones.solve(hue, nv, Tones.tone(c))
        fun near(c: Int) = if (gray) c else harmonize(c, hue)
        val g = SyntaxRoles(
            comment = variant(b.comment), operator = variant(b.operator),
            keyword = near(b.keyword), string = near(b.string), number = near(b.number),
            function = near(b.function), type = near(b.type), property = near(b.property),
        )
        return readable(g, backgrounds(r), dark)
    }

    /** 色相往 [toward] 转：差的一半、最多 15°（Material 的 `Blend.harmonize`，色相在 OKLCH 里算），彩度、色调不变。 */
    fun harmonize(c: Int, toward: Double): Int {
        val lch = Tones.oklch(c)
        val d = Tones.hueDistance(lch.h, toward)
        val turn = min(d * 0.5, 15.0)
        val diff = ((toward - lch.h) % 360 + 360) % 360
        val h = (lch.h + if (diff <= 180) turn else -turn + 360) % 360
        return Tones.solve(h, lch.c, Tones.tone(c))
    }

    private fun readable(s: SyntaxRoles, bgs: IntArray, dark: Boolean): SyntaxRoles {
        fun fix(c: Int) = ensureContrast(c, bgs, dark)
        return SyntaxRoles(
            comment = fix(s.comment), operator = fix(s.operator), keyword = fix(s.keyword), string = fix(s.string),
            number = fix(s.number), function = fix(s.function), type = fix(s.type), property = fix(s.property),
        )
    }

    /** [c] 在每一种 [bgs] 上的最低对比度。 */
    fun worstContrast(c: Int, bgs: IntArray): Double = bgs.minOf { Tones.contrast(c, it) }

    /**
     * 够 [MIN_CONTRAST] 的原样交回；不够的保持色相、彩度，色调往远离底色的一边（浅色往暗、深色往亮）挪到刚好够（二分）。
     */
    fun ensureContrast(c: Int, bgs: IntArray, dark: Boolean): Int {
        if (worstContrast(c, bgs) >= MIN_CONTRAST) return c
        val lch = Tones.oklch(c)
        val start = Tones.tone(c)
        var ok = if (dark) 100.0 else 0.0
        var bad = start
        repeat(18) {
            val mid = (ok + bad) / 2
            if (worstContrast(Tones.solve(lch.h, lch.c, mid), bgs) >= MIN_CONTRAST) ok = mid else bad = mid
        }
        return Tones.solve(lch.h, lch.c, ok)
    }
}
