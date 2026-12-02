package io.github.miyu_agent.litemiyu.acp

import org.json.JSONArray
import org.json.JSONObject

// 读 JSON 的几个小工具。不用 optString、optInt 这一类：Android 自带的 org.json 和桌面版的 org.json 在「值是 null」
// 「值的类型不对」时交回的东西不一样（例如 Android 的 optString 对 null 交回字符串 "null"），这里一律照类型判断，
// 类型不对的当作没有。数字一律经 Number 取，不管实现交回的是 Integer、Long、Double 还是 BigDecimal。

/** 字符串；没有、是 null、不是字符串的都是 null。 */
internal fun JSONObject.str(key: String): String? = opt(key) as? String

/** 整数（能放进 Long 的）；没有、不是数字的都是 null。 */
internal fun JSONObject.long(key: String): Long? = (opt(key) as? Number)?.toLong()

internal fun JSONObject.int(key: String): Int? = (opt(key) as? Number)?.toInt()

internal fun JSONObject.double(key: String): Double? = (opt(key) as? Number)?.toDouble()

internal fun JSONObject.bool(key: String): Boolean? = opt(key) as? Boolean

internal fun JSONObject.obj(key: String): JSONObject? = opt(key) as? JSONObject

internal fun JSONObject.arr(key: String): JSONArray? = opt(key) as? JSONArray

/** 有这一格，并且不是 null。 */
internal fun JSONObject.present(key: String): Boolean = has(key) && !isNull(key)

/** 原样的值：JSONObject.NULL 换成 Kotlin 的 null，别的不变。 */
internal fun JSONObject.raw(key: String): Any? = unwrap(opt(key))

internal fun unwrap(value: Any?): Any? = if (value == null || value == JSONObject.NULL) null else value

/** 数组里的对象（不是对象的元素跳过）。 */
internal fun JSONArray.objects(): List<JSONObject> = (0 until length()).mapNotNull { optJSONObjectSafe(it) }

/** 数组里的字符串（不是字符串的元素跳过）。 */
internal fun JSONArray.strings(): List<String> = (0 until length()).mapNotNull { opt(it) as? String }

private fun JSONArray.optJSONObjectSafe(index: Int): JSONObject? = opt(index) as? JSONObject

/** 照 `键 to 值` 造对象；值是 null 的那一格不写。 */
internal fun jsonOf(vararg pairs: Pair<String, Any?>): JSONObject {
    val o = JSONObject()
    for ((k, v) in pairs) if (v != null) o.put(k, v)
    return o
}

/** 照列表造数组。 */
internal fun jsonArrayOf(items: Iterable<Any?>): JSONArray {
    val a = JSONArray()
    for (item in items) a.put(item ?: JSONObject.NULL)
    return a
}

/** JSON-RPC 的编号做成能当表键的写法：数字一律 Long，字符串原样，别的（不合规矩的）原样。 */
internal fun idKey(id: Any?): Any? = when (id) {
    is Number -> id.toLong()
    else -> id
}

/** 日志里给一行坏消息看个开头：最多 [max] 个字符。 */
internal fun preview(line: String, max: Int = 120): String =
    if (line.length <= max) line else line.substring(0, max) + "…(${line.length} chars)"
