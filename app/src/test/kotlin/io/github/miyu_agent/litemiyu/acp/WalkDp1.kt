package io.github.miyu_agent.litemiyu.acp

import org.json.JSONObject

/**
 * 帮手一百四十二在模拟器（API 37）上对着核心 e83b205 走 DP-1 存下的收发（test/resources/acp/dp1-walk-e83b205.jsonl，每行 walk、tag、request、
 * response、notifications）：删一家、删一个模型时回的 `cleared`，没有默认模型时开会话、读会话、不换就发话、换了再说，英文核心的同一路。
 */
object WalkDp1 {
    private val records: Map<String, JSONObject> by lazy {
        val text = checkNotNull(WalkDp1::class.java.getResourceAsStream("/acp/dp1-walk-e83b205.jsonl")) { "missing walk" }
            .bufferedReader(Charsets.UTF_8).readText()
        val out = LinkedHashMap<String, JSONObject>()
        for (line in text.lines()) {
            if (line.isBlank() || line.startsWith("#")) continue
            val o = JSONObject(line)
            out.putIfAbsent(o.getString("tag"), o)
        }
        out
    }

    /** 整条（request、response、notifications）。同名的（几次握手）取头一条。 */
    fun record(tag: String): JSONObject = checkNotNull(records[tag]) { "no record $tag" }

    /** 那一条的回答（带 `result` 或者 `error`）。 */
    fun response(tag: String): JSONObject = record(tag).getJSONObject("response")

    /** 那一条收到的通知里的 `session/update` 的 `update`。 */
    fun updates(tag: String): List<JSONObject> = record(tag).optJSONArray("notifications")?.let { a ->
        (0 until a.length()).map { a.getJSONObject(it) }.filter { it.optString("method") == "session/update" }.map { it.getJSONObject("params").getJSONObject("update") }
    }.orEmpty()
}
