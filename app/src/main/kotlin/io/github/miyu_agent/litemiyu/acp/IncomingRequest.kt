package io.github.miyu_agent.litemiyu.acp

import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 对方发来的一个请求，等我们回答。[id] 是对方起的编号（原样回过去），[params] 是参数原样（没有的是 null）。
 *
 * 只能回一次：[respond]、[fail] 第二次调用时什么都不发，交回 false。对方用 `$/cancel_request` 收回了这一问、或者连接断了
 * 以后，[withdrawn] 为真；这时再回也不发（交回 false），对方已经不等了。
 */
class IncomingRequest internal constructor(
    val id: Any,
    val method: String,
    val params: Any?,
    private val connection: JsonRpc,
) {
    private val done = AtomicBoolean(false)

    @Volatile
    var withdrawn: Boolean = false
        private set

    /** 回成功。[result] 是 JSONObject、JSONArray、字符串、数字、布尔，或者 null。发出去了交回 true。 */
    suspend fun respond(result: Any?): Boolean =
        send(JSONObject().put("result", result ?: JSONObject.NULL))

    /** 回错误。 */
    suspend fun fail(code: Int, message: String, data: Any? = null): Boolean {
        val error = JSONObject().put("code", code).put("message", message)
        if (data != null) error.put("data", data)
        return send(JSONObject().put("error", error))
    }

    private suspend fun send(body: JSONObject): Boolean {
        if (withdrawn || !done.compareAndSet(false, true)) return false
        connection.answered(this)
        body.put("jsonrpc", "2.0").put("id", id)
        try {
            connection.write(body)
        } catch (e: IOException) {
            throw ConnectionClosedException("connection closed while answering $method", e)
        }
        return true
    }

    internal fun withdraw() {
        withdrawn = true
    }

    override fun toString(): String = "IncomingRequest(id=$id, method=$method)"
}
