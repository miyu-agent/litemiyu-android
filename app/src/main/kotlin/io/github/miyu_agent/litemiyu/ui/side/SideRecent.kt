package io.github.miyu_agent.litemiyu.ui.side

import io.github.miyu_agent.litemiyu.acp.SessionInfo

/**
 * 「最近会话」列哪几个（终端 `lm2-ui/src/ui/recent.rs` 的 `lines`）：照会话列表的先后（最近有动静的在前），列 [count] 个；当前这个
 * 在原位（切过去不顶到最上面，难找）；还没进列表的（刚开的）排第一行；排在名额以外的，前面的少列一个、它接在最后。
 * [current] 的标题照正文的（列表里的可能还是旧的）。列表是左边抽屉用的那一份（`Listed.visible` 以后），不另取。
 */
object SideRecent {
    data class Row(val info: SessionInfo, val current: Boolean)

    fun rows(listed: List<SessionInfo>, current: String?, currentTitle: String?, currentCwd: String, count: Int = SideLists.ROWS): List<Row> {
        if (count <= 0) return emptyList()
        val rows = listed.map { info ->
            val me = info.sessionId == current
            Row(if (me && currentTitle != null) info.copy(title = currentTitle) else info, me)
        }.toMutableList()
        if (current != null && rows.none { it.current }) {
            rows.add(0, Row(SessionInfo(current, currentCwd, currentTitle, null), true))
        }
        val at = rows.indexOfFirst { it.current }
        if (at >= count) {
            val mine = rows.removeAt(at)
            return rows.take(count - 1) + mine
        }
        return rows.take(count)
    }
}
