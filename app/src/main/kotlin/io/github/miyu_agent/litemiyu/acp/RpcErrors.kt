package io.github.miyu_agent.litemiyu.acp

import java.io.IOException

/**
 * 对方回了一个 JSON-RPC 错误。[message] 是对方给人看的那句话，[data] 是 `error.data` 原样（JSONObject、JSONArray、
 * 字符串、数字、布尔，没有的是 null）。
 */
open class RpcException(val code: Int, message: String, val data: Any?) : Exception(message) {
    /** `data` 是对象时取其中的一格字符串，例如核心一轮出错时的 `data.class`、设置扩展的 `data.reason`。 */
    fun dataString(key: String): String? = (data as? org.json.JSONObject)?.str(key)

    companion object {
        const val PARSE_ERROR = -32700
        const val INVALID_REQUEST = -32600
        const val METHOD_NOT_FOUND = -32601
        const val INVALID_PARAMS = -32602
        const val INTERNAL_ERROR = -32603

        /** 规范：请求被取消。 */
        const val REQUEST_CANCELLED = -32800

        /** 规范：需要认证。 */
        const val SERVER_ERROR = -32000

        /** LiteMiyu 的设置扩展：联网失败（docs/01-设置扩展方法.md，`data.reason` 是 network、timeout、http）。 */
        const val NETWORK_ERROR = -32050

        /** 规范：说的东西（比如会话）不在。 */
        const val NOT_FOUND = -32002
    }
}

/**
 * 连接断了：对方退出、管道断了、我们自己关了。断开时还在等回答的请求都以它结束，之后发的请求也立刻以它失败。
 * [cause] 是读的一头碰到的错误（正常读到头的是 null）。
 */
class ConnectionClosedException(message: String, cause: Throwable? = null) : IOException(message, cause)
