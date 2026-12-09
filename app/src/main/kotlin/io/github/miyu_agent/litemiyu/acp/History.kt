package io.github.miyu_agent.litemiyu.acp

import org.json.JSONObject

// 分段载入（核心 `_meta.litemiyu.history` 1，docs/01 第三十六节）：session/load 只重放最近几轮（[Replay]），更早的照游标一段段取（[HistoryApi]），
// 跳转用核心列的你说过的话（[SpokenLine]）。游标对应用是不透明的字，原样传回，不拆、不拼、不存到下一次载入以后。

/** session/load 的 `_meta.litemiyu.replay`：最近 [turns] 轮，几轮合起来大约过了 [maxBytes] 就在轮的边界停（至少一轮）。 */
data class Replay(val turns: Int, val maxBytes: Long? = null) {
    fun toJson(): JSONObject = jsonOf("turns" to turns, "maxBytes" to maxBytes)
}

/** 带 [Replay] 载入的回答里的 `_meta.litemiyu.history`：这一段最早那一轮前面的游标、更早的还有没有。 */
data class HistoryCursor(val before: String?, val more: Boolean) {
    companion object {
        fun of(result: JSONObject?): HistoryCursor? = result?.obj("_meta")?.obj("litemiyu")?.obj("history")?.let {
            HistoryCursor(it.str("before"), it.bool("more") == true)
        }
    }
}

/**
 * `_litemiyu/session/history` 的一段：[updates] 照先后（每一条和 session/update 的 `params.update` 一样，多带轮号）；[before]、[more]
 * 是这一段前面的游标、还有没有更早的；[after]、[moreAfter] 是这一段后面的游标、后面还有没有。
 */
data class HistoryPage(
    val updates: List<SessionUpdate>,
    val before: String?,
    val after: String?,
    val more: Boolean,
    val moreAfter: Boolean,
) {
    companion object {
        fun parse(o: JSONObject): HistoryPage = HistoryPage(
            need(o.arr("updates"), "updates").objects().map(SessionUpdate::parse),
            o.str("before"),
            o.str("after"),
            o.bool("more") == true,
            o.bool("moreAfter") == true,
        )
    }
}

/**
 * 这个会话里人说过的一句（`_litemiyu/session/spoken`，旧的在前）：[text] 是前 60 个字（只有附件的是空串），[attachments] 附了几样，
 * [at] 写进日志的时刻（毫秒，很旧的日志没有），[turn] 是它所在那一轮的轮号，[cursor] 指这一轮（照它往后取，取回来的第一轮就是它）。
 */
data class SpokenLine(val cursor: String, val turn: Long, val text: String, val attachments: Int, val at: Long?) {
    companion object {
        fun parse(o: JSONObject): SpokenLine? {
            val cursor = o.str("cursor") ?: return null
            val turn = o.long("turn") ?: return null
            return SpokenLine(cursor, turn, o.str("text").orEmpty(), o.int("attachments") ?: 0, o.long("at"))
        }
    }
}

/** 一条重放、一段里的更新带的轮号（`_meta.litemiyu.turn` 是数字的；`usage_update` 的那一格是这一轮的明细，不算）。 */
fun SessionUpdate.turnTag(): Long? = turnOf(raw)

/** 游标失效（会话撤回、恢复、压缩、清空过）：-32602、`data.reason` 是 `stale_cursor`。客户端重新载入会话拿新的游标。 */
val RpcException.staleCursor: Boolean get() = code == RpcException.INVALID_PARAMS && dataString("reason") == "stale_cursor"

/** 分段载入的几个扩展方法（核心带 `_meta.litemiyu.history` 时才能用）。出错抛 [RpcException]。 */
class HistoryApi(private val client: AcpClient) {
    /** 往前取 [before] 前面的 [turns] 轮（更早的）。 */
    suspend fun before(sessionId: String, before: String, turns: Int, maxBytes: Long? = null): HistoryPage =
        page(jsonOf("sessionId" to sessionId, "before" to before, "turns" to turns, "maxBytes" to maxBytes))

    /** 从 [from] 那一轮起往后取 [turns] 轮。 */
    suspend fun from(sessionId: String, from: String, turns: Int, maxBytes: Long? = null): HistoryPage =
        page(jsonOf("sessionId" to sessionId, "from" to from, "turns" to turns, "maxBytes" to maxBytes))

    private suspend fun page(params: JSONObject): HistoryPage = decode(HISTORY) {
        HistoryPage.parse(resultObject(HISTORY, client.call(HISTORY, params)))
    }

    /** 人说过的每一句，旧的在前。 */
    suspend fun spoken(sessionId: String): List<SpokenLine> = decode(SPOKEN) {
        val o = resultObject(SPOKEN, client.call(SPOKEN, jsonOf("sessionId" to sessionId)))
        need(o.arr("items"), "items").objects().mapNotNull(SpokenLine::parse)
    }

    companion object {
        const val HISTORY = "_litemiyu/session/history"
        const val SPOKEN = "_litemiyu/session/spoken"
    }
}
