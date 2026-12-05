package io.github.miyu_agent.litemiyu.ui.markdown

/**
 * 表格每一列多宽（照 miyu-web `markdown.css` 的表格：照这一栏的宽排、铺得下就不横着滚，字在格子里折行；一格最窄约 4 个字宽，
 * 列多到连这样都放不下才横着滚）。[natural] 是每一列不折行时最宽的那一格（已经封顶），[least] 是每一列最窄能给多宽，[room] 是这一栏的宽。
 *
 * - 都放得下：照 [natural]。
 * - 照最窄的都放不下：照 [least]（外面横着滚）。
 * - 中间：每一列先给最窄的，剩下的照「还想要多少」（natural − least）按比例分，加起来正好是 [room]。
 */
object TableFit {
    fun widths(natural: IntArray, least: IntArray, room: Int): IntArray {
        val n = natural.size
        val lo = IntArray(n) { minOf(natural[it], least[it]) }
        if (natural.sum() <= room) return natural.copyOf()
        if (lo.sum() >= room) return lo
        val want = IntArray(n) { natural[it] - lo[it] }
        val wantSum = want.sum().toLong()
        val spare = room - lo.sum()
        val out = IntArray(n) { lo[it] + (want[it] * spare.toLong() / wantSum).toInt() }
        // 除不尽剩下的几个像素给想要的最多的那一列
        val left = room - out.sum()
        if (left > 0 && n > 0) out[want.indices.maxBy { want[it] }] += left
        return out
    }
}
