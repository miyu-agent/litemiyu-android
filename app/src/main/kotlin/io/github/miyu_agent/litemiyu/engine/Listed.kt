package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.acp.SessionInfo

/**
 * 抽屉里列哪些会话（纯函数）：一句话都没说过的不列、不算进会话数（miyu-web 左栏同样：新会话说第一句话以前不在列表里）。
 * 核心的 session/list 里没有标题的就是没说过话的（标题没起好时核心用第一句话当标题）；只有图、没字的第一句核心给不出标题，
 * 这种照应用自己知道的算：正在看的说过话（[currentSpoke]）、在跑的（[busy]）照列。
 */
internal object Listed {
    fun visible(all: List<SessionInfo>, current: String?, currentSpoke: Boolean, busy: Set<String>): List<SessionInfo> =
        all.filter { it.title != null || (it.sessionId == current && currentSpoke) || it.sessionId in busy }
}
