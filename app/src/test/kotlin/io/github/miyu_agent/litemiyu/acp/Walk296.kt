package io.github.miyu_agent.litemiyu.acp

import org.json.JSONObject

/**
 * 帮手四十二在模拟器上对着真核心 296f507 走模型这一层、会话改名时存下的收发（test/resources/acp/models-rename-walk-296f507.jsonl，
 * 每行 walk、tag、request、result 或 error、notifications）。[walk] 是 `models296f507` 或 `rename296f507`。
 */
object Walk296 {
    private val records: Map<String, JSONObject> by lazy {
        val text = checkNotNull(Walk296::class.java.getResourceAsStream("/acp/models-rename-walk-296f507.jsonl")) { "missing walk" }
            .bufferedReader(Charsets.UTF_8).readText()
        val out = LinkedHashMap<String, JSONObject>()
        for (line in text.lines()) {
            if (line.isBlank() || line.startsWith("#")) continue
            val o = JSONObject(line)
            out.putIfAbsent(o.getString("walk") + ":" + o.getString("tag"), o)
        }
        out
    }

    fun record(walk: String, tag: String): JSONObject = checkNotNull(records["$walk:$tag"]) { "no record $walk:$tag" }

    fun models(tag: String): JSONObject = record("models296f507", tag)

    fun rename(tag: String): JSONObject = record("rename296f507", tag)

    /** 抄录里核心收到的参数。 */
    fun params(r: JSONObject): JSONObject = r.getJSONObject("request").optJSONObject("params") ?: JSONObject()
}

/** 帮手四十四对着真核心 16b6a07 存下的收发（test/resources/acp/custom-counts-walk-16b6a07.jsonl）：手动加的模型、用量里的次数。 */
object Walk16 {
    private val records: Map<String, JSONObject> by lazy {
        val text = checkNotNull(Walk16::class.java.getResourceAsStream("/acp/custom-counts-walk-16b6a07.jsonl")) { "missing walk" }
            .bufferedReader(Charsets.UTF_8).readText()
        val out = LinkedHashMap<String, JSONObject>()
        for (line in text.lines()) {
            if (line.isBlank() || line.startsWith("#")) continue
            val o = JSONObject(line)
            out.putIfAbsent(o.getString("walk") + ":" + o.getString("tag"), o)
        }
        out
    }

    fun custom(tag: String): JSONObject = checkNotNull(records["custom16b6a07:$tag"]) { "no record $tag" }

    fun counts(tag: String): JSONObject = checkNotNull(records["counts16b6a07:$tag"]) { "no record $tag" }
}
