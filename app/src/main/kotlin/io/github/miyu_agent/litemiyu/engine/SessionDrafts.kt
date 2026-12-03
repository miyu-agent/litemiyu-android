package io.github.miyu_agent.litemiyu.engine

/**
 * 每个会话输入框里没发的字和附件区里的附件（docs/02 第十节）：切走时记在原来那个会话名下，切回来放回去（同终端 `app/typing.rs`）。
 * 只在主线程上用；没东西的会话不占地方。应用进程没了就没了（不落盘）。
 */
class SessionDrafts {
    data class Draft(val text: String, val attachments: List<Attachment>)

    private val bySession = HashMap<String, Draft>()

    fun put(sessionId: String, text: String, attachments: List<Attachment>) {
        if (text.isEmpty() && attachments.isEmpty()) bySession.remove(sessionId) else bySession[sessionId] = Draft(text, attachments)
    }

    fun take(sessionId: String): Draft? = bySession.remove(sessionId)

    val size: Int get() = bySession.size
}
