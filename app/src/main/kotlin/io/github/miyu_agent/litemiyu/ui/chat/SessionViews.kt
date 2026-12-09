package io.github.miyu_agent.litemiyu.ui.chat

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.snapshots.SnapshotStateMap

/**
 * 一个会话在对话页上自己的那一份（docs/02 第十节「跟着会话走的」、第十一节）：列表滚到哪（[Follower.state]）、跟随器的状态（跟着、
 * 钉着、停在长回答的第一行、哪几段停过、垫着的空白）、展开了哪几段。切走时留着，切回来接着用：不串、不跳。
 */
@Stable
class SessionView(internal val trims: Int = 0) {
    val follower = Follower(LazyListState())
    val open: SnapshotStateMap<String, Boolean> = mutableStateMapOf()
}

/** 各会话的 [SessionView]：最近用过的留 [keep] 份（同 Engine 在内存里留的会话数），多的里面最久没看的扔掉，再切过去从最底下开始。 */
class SessionViews(private val keep: Int = 8) {
    private val map = object : LinkedHashMap<String?, SessionView>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String?, SessionView>?) = size > keep
    }

    /**
     * [trims]：这个会话离开时放掉过几次手里的行（分段载入，[io.github.miyu_agent.litemiyu.engine.OpenSession.trims]）。变了的换一份新的：
     * 原来记的位置在放掉的那些行上，切回来从最底下看起。
     */
    fun of(sessionId: String?, trims: Int = 0): SessionView {
        val v = map[sessionId]
        if (v != null && v.trims == trims) return v
        return SessionView(trims).also { map[sessionId] = it }
    }
}
