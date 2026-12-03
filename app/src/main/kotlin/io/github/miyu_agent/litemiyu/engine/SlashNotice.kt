package io.github.miyu_agent.litemiyu.engine

/**
 * 「/clear」这一轮（docs/02 第十一节第 13 条）：现在钉的核心把结果报成一段 AI 的回答（`acp.cleared` 的字，没有别的标记），应用照
 * 你说的那句话认出来，画成一行系统说明（miyu-web `compactedNote` 的「上下文已清空」、终端 `cleared`），不画你的那句话和收尾行。
 * 清空成了的那一行对话区顶到最上面（miyu-web `follow.js` 的 `toTop`）；没清（本来就是空的）照核心的原话画一行。
 */
object SlashNotice {
    /** 你说的就是这一条命令（前后的空白不算）。 */
    fun isClear(said: String): Boolean = said.trim() == "/clear"

    /** 核心回的是「清空了」：照核心 `resources/tui/cli/` 下 zh.json、en.json 的 `acp.cleared`（中文、英文）。 */
    fun isCleared(reply: String): Boolean = reply.trim() in CLEARED

    private val CLEARED = setOf("上下文已清空。", "The context was cleared.")
}
