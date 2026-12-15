package io.github.miyu_agent.litemiyu.engine

/**
 * 两段字按行比出差异（最长公共子序列）。核心给的是「改掉的 → 改成的」那几行（edit）或者整份新内容（write，原来的是 null），
 * 一般都短；两边相乘超过 [MAX_CELLS] 时不比，整段删、整段加。
 */
object LineDiff {
    private const val MAX_CELLS = 250_000

    fun of(path: String, oldText: String?, newText: String): FileDiff {
        val old = if (oldText.isNullOrEmpty()) emptyList() else split(oldText)
        val new = if (newText.isEmpty()) emptyList() else split(newText)
        val lines = if (old.size.toLong() * new.size > MAX_CELLS) {
            old.map { DiffLine(DiffKind.REMOVED, it) } + new.map { DiffLine(DiffKind.ADDED, it) }
        } else {
            lcs(old, new)
        }
        return FileDiff(path, lines, lines.count { it.kind == DiffKind.ADDED }, lines.count { it.kind == DiffKind.REMOVED }, created = oldText == null)
    }

    /** 按行切，末尾的换行不算多出一行。 */
    private fun split(s: String): List<String> = s.removeSuffix("\n").split('\n')

    private fun lcs(a: List<String>, b: List<String>): List<DiffLine> {
        val n = a.size
        val m = b.size
        // len[i][j]：a 从 i 起、b 从 j 起的最长公共子序列的长度。
        val len = Array(n + 1) { IntArray(m + 1) }
        for (i in n - 1 downTo 0) {
            for (j in m - 1 downTo 0) {
                len[i][j] = if (a[i] == b[j]) len[i + 1][j + 1] + 1 else maxOf(len[i + 1][j], len[i][j + 1])
            }
        }
        val out = ArrayList<DiffLine>(n + m)
        var i = 0
        var j = 0
        while (i < n && j < m) {
            when {
                a[i] == b[j] -> {
                    out.add(DiffLine(DiffKind.SAME, a[i])); i++; j++
                }
                len[i + 1][j] >= len[i][j + 1] -> {
                    out.add(DiffLine(DiffKind.REMOVED, a[i])); i++
                }
                else -> {
                    out.add(DiffLine(DiffKind.ADDED, b[j])); j++
                }
            }
        }
        while (i < n) out.add(DiffLine(DiffKind.REMOVED, a[i++]))
        while (j < m) out.add(DiffLine(DiffKind.ADDED, b[j++]))
        return out
    }
}
