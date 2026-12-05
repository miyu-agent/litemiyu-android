package io.github.miyu_agent.litemiyu.engine

/** 排着队的一句话和它的附件。[id] 在这个进程里不重（撤回时用）。 */
data class Queued(val id: Long, val text: String, val attachments: List<Attachment> = emptyList())

/**
 * 当前会话排着队的话（docs/02 第七节第 4 条）：AI 回答的时候发的话排在这里，这一轮结束后一次发一条。
 * [held] 不是 null：核心退出了、或者全部停下了（[Hold]），排着的没有发出去，等人点「发送」、说下一句或者撤回。
 */
data class MessageQueue(val items: List<Queued> = emptyList(), val held: Hold? = null) {
    val isEmpty: Boolean get() = items.isEmpty()
}

/** 排着的话为什么停着没发（打断、出错以后照终端接着发，不停着：[afterTurn]）。 */
enum class Hold {
    /** 核心退出了。 */
    CORE_EXITED,

    /**
     * 全部停下了（`/stop`、「全部停止」，同终端 `/stop`）：留着不发，你下次说话（或者点「发送」）时排着的和这一句一起并成一句发出去
     * （[Engine.send]、[Engine.sendNow]）。
     */
    STOPPED,
}

/**
 * 每个会话一份队（键是会话编号），只在 Engine 的线程上改。切走的会话的队留着，切回来还在；应用进程没了就没了（不落盘）。
 */
internal class Queues {
    private val bySession = HashMap<String, MessageQueue>()
    private var nextId = 1L

    fun of(session: String?): MessageQueue = session?.let { bySession[it] } ?: EMPTY

    fun add(session: String, text: String, attachments: List<Attachment> = emptyList()): MessageQueue =
        put(session, of(session).let { it.copy(items = it.items + Queued(nextId++, text, attachments)) })

    /** 取出最前面的一条（要发出去了），停着的标记一起清掉。没有的交回 null。 */
    fun take(session: String): Queued? {
        val q = of(session)
        val head = q.items.firstOrNull() ?: return null
        put(session, MessageQueue(q.items.drop(1)))
        return head
    }

    /** 取出全部（打断、出错以后一起发），停着的标记一起清掉。 */
    fun takeAll(session: String): List<Queued> {
        val q = of(session)
        put(session, EMPTY)
        return q.items
    }

    /** 撤回 [id]；已经发出去了（不在队里）的交回 null。 */
    fun withdraw(session: String, id: Long): Queued? {
        val q = of(session)
        val hit = q.items.firstOrNull { it.id == id } ?: return null
        val rest = q.items - hit
        put(session, if (rest.isEmpty()) EMPTY else q.copy(items = rest))
        return hit
    }

    /** 队里有话时停下（[why]）；空的不记。 */
    fun hold(session: String, why: Hold) {
        val q = of(session)
        if (!q.isEmpty) put(session, q.copy(held = why))
    }

    fun drop(session: String) {
        bySession.remove(session)
    }

    private fun put(session: String, q: MessageQueue): MessageQueue {
        if (q.isEmpty && q.held == null) bySession.remove(session) else bySession[session] = q
        return q
    }

    companion object {
        val EMPTY = MessageQueue()
    }
}
