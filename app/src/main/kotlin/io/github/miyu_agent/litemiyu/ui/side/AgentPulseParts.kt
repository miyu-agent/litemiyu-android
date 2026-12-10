package io.github.miyu_agent.litemiyu.ui.side

/**
 * 子代理那一行下面那一行小字怎么分段（[AgentPulse]）：[label] 是「在等模型回答」（放不下时只截它），[rest] 接在后面、一直写全：
 * 「 · 42s」「 · 2 条消息没读到」，没在等模型时只有「2 条消息没读到」。两样都没有的：都是空的，这一行空着（位置照旧留着）。
 */
internal data class AgentPulseParts(val label: String?, val rest: String) {
    /** 整行的字（量宽用）。 */
    val whole: String get() = label.orEmpty() + rest

    companion object {
        /** [waited] 是「在等模型回答」和写好的用时（等够 5 秒才给），[unread] 是写好的「N 条消息没读到」。 */
        fun of(waited: Pair<String, String>?, unread: String?): AgentPulseParts {
            if (waited == null) return AgentPulseParts(null, unread.orEmpty())
            val rest = buildString {
                append(SEP).append(waited.second)
                if (unread != null) append(SEP).append(unread)
            }
            return AgentPulseParts(waited.first, rest)
        }

        /**
         * 写全的 [full] 放得下（[measure] 量出的宽不过 [room]）就用它；放不下换短的说法 [short]（「在等模型 · 42s · 2 条未读」，
         * 英文「Waiting · 42s · 2 unread」），还放不下的照旧只截打头那几个字（帮手一百四十一的规矩）。两样一起换：只换一样，
         * 英文、字体 1.3 时「Waiting for the model」照样被截成「Wai…」（帮手一百四十四量的）。
         */
        fun pick(full: AgentPulseParts, short: AgentPulseParts, room: Int, measure: (String) -> Int): AgentPulseParts =
            if (full.whole.isEmpty() || measure(full.whole) <= room) full else short

        /** 两段之间（同原来的「 · 」）。 */
        const val SEP = " · "
    }
}
