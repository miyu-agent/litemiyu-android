package io.github.miyu_agent.litemiyu.acp

import org.json.JSONObject

/**
 * `/compact`、`/clear` 的结果那一段（`agent_message_chunk`）另带的 `_meta.litemiyu.notice`（docs/01 第八节，核心 AD-43 起）：
 * [command] 是 `compact`、`clear`，[result] 是 `compacted`、`nothing_to_compact`、`failed`、`cleared`、`nothing_to_clear`，
 * 压完了的另带压缩前后的 token 数 [before]、[after]。
 */
data class SlashResult(val command: String, val result: String, val before: Long? = null, val after: Long? = null) {
    val cleared: Boolean get() = command == "clear" && result == "cleared"
    val compacted: Boolean get() = command == "compact" && result == "compacted"
    val failed: Boolean get() = result == "failed"
}

/** 一段回答带不带结果的标记（没带的、旧的核心是 null）。 */
fun slashResultOf(update: JSONObject?): SlashResult? {
    val n = update?.obj("_meta")?.obj("litemiyu")?.obj("notice") ?: return null
    val command = n.str("command") ?: return null
    val result = n.str("result") ?: return null
    return SlashResult(command, result, n.long("before"), n.long("after"))
}

/**
 * `compaction_update` 另带的 `_meta.litemiyu`（docs/01 第八节）：[manual] 是 `/compact`（`trigger` 是 `manual`），别的是自动压缩；
 * `completed` 的另带压缩前后的 token 数和 [prepared]（用的是提前在后台压好的那一份）。
 */
data class CompactionMeta(val manual: Boolean, val before: Long?, val after: Long?, val prepared: Boolean)

fun compactionMetaOf(update: JSONObject?): CompactionMeta {
    val m = update?.obj("_meta")?.obj("litemiyu")
    return CompactionMeta(m?.str("trigger") == "manual", m?.long("before"), m?.long("after"), m?.bool("prepared") == true)
}

/**
 * 载入旧会话时重放的那几条另带的时刻（docs/01 第七节，核心 AD-42 起，能力号 `replayTimes`）：毫秒，从 1970 年起算的 UTC 时刻。
 * 思考带 [startedAt]、[endedAt]、[tookMs]；工具调用带 [startedAt]；收尾的 `tool_call_update` 带 [endedAt]、再带一遍 [startedAt]。
 * 实时报的不带（交回 null）。
 */
data class ReplayTimes(val startedAt: Long?, val endedAt: Long?, val tookMs: Long?)

fun replayTimesOf(update: JSONObject?): ReplayTimes? {
    val m = update?.obj("_meta")?.obj("litemiyu") ?: return null
    val t = ReplayTimes(m.long("startedAt"), m.long("endedAt"), m.long("tookMs"))
    return t.takeIf { it.startedAt != null || it.endedAt != null }
}
