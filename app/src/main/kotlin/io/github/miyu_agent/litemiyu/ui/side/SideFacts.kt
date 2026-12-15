package io.github.miyu_agent.litemiyu.ui.side

import io.github.miyu_agent.litemiyu.acp.ContextState
import io.github.miyu_agent.litemiyu.acp.SessionUsage
import io.github.miyu_agent.litemiyu.engine.ChatItem
import io.github.miyu_agent.litemiyu.engine.OpenSession
import io.github.miyu_agent.litemiyu.engine.StepStatus
import io.github.miyu_agent.litemiyu.engine.Usage
import io.github.miyu_agent.litemiyu.engine.UsageCell

/**
 * 状态面板要的（docs/02 第二十节，[StatusSheet]）：都从正在看的会话（`Engine.open`）的那一份取，和用量那一行、时间线同一个来源，不另要、
 * 不另算。面板开着时 Engine 每交出一次会话的状态就照它重算一份，和上一份一样的（出字时多半是）面板不重组。
 */
data class SideFacts(
    val sessionId: String?,
    val title: String?,
    /** 这个会话用的预设的名字（核心给的，改了、删了的已经带上说明）；核心没给的是 null，不写。 */
    val preset: String?,
    val cwd: String,
    val usage: Usage?,
    val sessionUsage: SessionUsage?,
    /** 上下文卡住了（超过窗口、压缩失败）：上下文那一段的数和进度条画错误色（同状态行）。 */
    val stuck: Boolean,
    /** 你说过的话，旧的在前（同正文）。 */
    val said: List<Said>,
) {
    /** 你说过的一句：[at] 是它在会话的消息里第几项（算「当前这一句」用），[line] 是第一行不空的字。 */
    data class Said(val key: String, val line: String, val at: Int)

    /**
     * 改过的一个文件：一共加、删了几行（做成了的写、改才算）；[created] 是头一次碰它就是新建的（同时间线差异卡片「新建」的认法：
     * 写入、没有删的行；核心的写入一律给 `oldText: null`，分不出更准的）。
     */
    data class Changed(val path: String, val added: Int, val removed: Int, val created: Boolean = false)

    companion object {
        fun of(s: OpenSession): SideFacts = SideFacts(
            sessionId = s.sessionId,
            title = s.title,
            preset = s.preset?.name,
            cwd = s.cwd,
            usage = s.usage,
            sessionUsage = s.sessionUsage,
            stuck = UsageCell.of(s).state.let { it == ContextState.OVER || it == ContextState.FAILED || it == ContextState.OTHER },
            said = said(s.items),
        )

        fun said(items: List<ChatItem>): List<Said> = items.mapIndexedNotNull { i, item ->
            (item as? ChatItem.User)?.let { Said(it.key, firstLine(it.text), i) }
        }

        /** 第一行不空的字（终端侧边栏「跳转消息」：只写第一行）。 */
        fun firstLine(text: String): String = text.lineSequence().firstOrNull { it.isNotBlank() }?.trim().orEmpty()

        /** 改过的文件（右侧边栏「文件修改」那张卡）：做成了的写、改按文件归在一起，先改的在前（miyu-web 仪表盘 `fileChanges`）。 */
        fun changed(items: List<ChatItem>): List<Changed> {
            val out = LinkedHashMap<String, Changed>()
            for (item in items) {
                if (item !is ChatItem.Steps) continue
                // 经命令改的文件（外层 `shell` 下面的 `apply_patch`）同样算（终端 `note_inner_change`）
                for (step in item.steps.flatMap { listOf(it) + it.inner }) {
                    if (step.status != StepStatus.DONE) continue
                    for (d in step.diffs) {
                        val was = out[d.path]
                        val created = was?.created ?: d.isNewFile(step)
                        out[d.path] = Changed(d.path, (was?.added ?: 0) + d.added, (was?.removed ?: 0) + d.removed, created)
                    }
                }
            }
            return out.values.toList()
        }
    }
}

/**
 * 侧边栏里几样数的写法，照终端 `meter.rs`（核心给的是原始的数，终端侧边栏自己照这几条写成字；token 数的短写法用 [io.github.miyu_agent.litemiyu.ui.chat.Format.tokens]，同状态行）。
 */
object SideNumbers {
    /** `percent_tenths`：几成，一位小数、整的不带 `.0`（`2.4k/128k · 1.9%`）；对半的往偶数进（`ratio`）。 */
    fun percentTenths(part: Long, whole: Long): String = tenths(ratio(part, whole, 1_000))

    /** `hit_rate`：缓存命中率，取整（四舍五入），到了 99.0 以上带一位小数（免得没全中写成 100）。 */
    fun hitRate(part: Long, whole: Long): String {
        val t = halfUp(part, whole, 1_000)
        return if (t < 990) halfUp(part, whole, 100).toString() else tenths(t)
    }

    /** 短编号：会话编号最后 8 个字（`session_id::short`，会话列表、正文里写的也是这个）。 */
    fun shortId(id: String): String = id.takeLast(8)

    private fun tenths(t: Long): String = if (t % 10 == 0L) (t / 10).toString() else "${t / 10}.${t % 10}"

    private fun ratio(part: Long, whole: Long, scale: Long): Long {
        if (whole <= 0) return 0
        val num = java.math.BigInteger.valueOf(part).multiply(java.math.BigInteger.valueOf(scale))
        val (q, r) = num.divideAndRemainder(java.math.BigInteger.valueOf(whole)).let { it[0].toLong() to it[1].toLong() }
        val twice = r * 2
        val up = twice > whole || (twice == whole && q % 2 == 1L)
        return q + if (up) 1 else 0
    }

    private fun halfUp(part: Long, whole: Long, scale: Long): Long {
        if (whole <= 0) return 0
        val num = java.math.BigInteger.valueOf(part).multiply(java.math.BigInteger.valueOf(scale))
        val den = java.math.BigInteger.valueOf(whole)
        return num.shiftLeft(1).add(den).divide(den.shiftLeft(1)).toLong()
    }
}

/** 跳转消息列几条（终端 `layout.json` 的 `sidebar_jumps` 是 8）；路径的写法。 */
object SideLists {
    const val ROWS = 8

    /** 「当前这一句」（终端 `parts.rs` 的 `current_said`）：在最底下的是最后一句；往上翻着的是视口最上面那一项往前最近的一句。 */
    fun current(said: List<SideFacts.Said>, topAt: Int?): String? {
        if (topAt == null) return said.lastOrNull()?.key
        return said.lastOrNull { it.at <= topAt }?.key
    }

    /**
     * 分段载入时（跳转的列表是核心列的 [spoken]，有还没载入的）的「当前这一句」：在最底下的是最后一句；往上翻着的是视口最上面那一项往前最近的、
     * 你说的那一句（[items] 里第 [topAt] 项往前）所在的轮，列表里轮号不比它大的最后一句。交回它在 [spoken] 里第几句。
     */
    fun currentSpoken(spoken: List<io.github.miyu_agent.litemiyu.acp.SpokenLine>, items: List<io.github.miyu_agent.litemiyu.engine.ChatItem>, topAt: Int?): Int? {
        if (spoken.isEmpty()) return null
        if (topAt == null) return spoken.size - 1
        var k = topAt.coerceAtMost(items.size - 1)
        var turn: Long? = null
        while (k >= 0 && turn == null) {
            turn = (items[k] as? io.github.miyu_agent.litemiyu.engine.ChatItem.User)?.turn
            k--
        }
        val t = turn ?: return null
        val at = spoken.indexOfLast { it.turn <= t }
        return at.takeIf { it >= 0 }
    }

    /** 列表里看得见的一项：在会话消息里第几项、倒着排的 offset（从视口下沿量到它的下沿）、高。 */
    data class Row(val at: Int, val offset: Int, val size: Int)

    /**
     * 屏幕上看得见的最上面那一项（同 `PinnedPick.pick` 的量法）：[view] 是视口多高（不算上面多排的那一截），[shown] 是列表往下挪了多少；
     * 下沿在视口里的几项里上沿最高的那一个，交回它在会话消息里第几项。
     */
    fun topRow(rows: List<Row>, view: Int, shown: Float): Int? = rows
        .map { r -> Triple(r.at, view - r.offset + shown - r.size, view - r.offset + shown) }
        .filter { it.third > 0f }
        .minByOrNull { it.second }?.first

    /** 列哪几条：[all] 为假时最近的 [ROWS] 条（旧的在上，同正文），交回列的和没列的条数。 */
    fun <T> tail(list: List<T>, all: Boolean): Pair<List<T>, Int> =
        if (all || list.size <= ROWS) list to 0 else list.takeLast(ROWS) to list.size - ROWS

    /**
     * 路径照斜杠折行（终端 `wrap_path`）：每个 `/` 后面加一个零宽空格（能断），一级目录里的字和字之间加连字符（U+2060，不断；
     * 不然汉字之间、`_` 前后也会断）。一级目录本身一行放不下的，排版照样按字折。
     */
    fun breakable(path: String): String {
        val out = StringBuilder(path.length * 2)
        val it = java.text.BreakIterator.getCharacterInstance()
        it.setText(path)
        var start = it.first()
        var end = it.next()
        var prev: String? = null
        while (end != java.text.BreakIterator.DONE) {
            val g = path.substring(start, end)
            if (prev != null) out.append(if (prev == "/") "\u200B" else if (g == "/") "" else "\u2060")
            out.append(g)
            prev = g
            start = end
            end = it.next()
        }
        return out.toString()
    }

    /** 拆成目录（带结尾的 `/`，没有的是空的）和文件名（终端 `files.rs` 的 `split`）。 */
    fun split(path: String): Pair<String, String> {
        val at = path.lastIndexOf('/')
        return if (at >= 0 && at + 1 < path.length) path.substring(0, at + 1) to path.substring(at + 1) else "" to path
    }
}
