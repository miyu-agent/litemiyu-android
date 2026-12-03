package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.acp.SessionInfo

/** 启动时进哪个会话（[openFirst]），纯函数。 */
internal object StartPick {
    /**
     * 回到上次正在看的 [last]：会话列表 [list] 里有它就是它；列表取不到（null）时照编号试一次（载入不成再说）；列表里没有了交回 null。
     */
    fun back(list: List<SessionInfo>?, last: String?): SessionInfo? {
        if (last.isNullOrEmpty()) return null
        if (list == null) return SessionInfo(last, "", null, null)
        return list.firstOrNull { it.sessionId == last }
    }

    /** 没记着上次的（或者它不在了）：同一个工作目录 [cwd] 里还没有标题的（一句话都没说过）最近的那个，接着用它，不另建。 */
    fun empty(list: List<SessionInfo>, cwd: String): SessionInfo? = list.firstOrNull { it.title == null && it.cwd == cwd }
}
