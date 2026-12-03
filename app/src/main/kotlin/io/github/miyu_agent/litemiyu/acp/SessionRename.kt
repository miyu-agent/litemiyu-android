package io.github.miyu_agent.litemiyu.acp

import org.json.JSONObject

// 会话改名（docs/01「五、会话改名」，核心 AD-40 起，能力号 `_meta.litemiyu.rename`）。会话要先开在这条连接上
// （session/new、load、resume 过）。成了核心另发一条 `session_info_update`，session/list 跟着变。

/** 自己起名（[title]，前后的空白核心去掉）；null 或空字是去掉标题。交回改成的标题（去掉了的是 null）。 */
suspend fun AcpClient.renameSession(sessionId: String, title: String?): String? =
    rename(JSONObject().put("sessionId", sessionId).put("title", title ?: JSONObject.NULL))

/** 让 AI 照最近几轮对话起一个（最多等 180 秒；取消调用的协程会发 `$/cancel_request`，核心回 -32800）。交回起好的标题。 */
suspend fun AcpClient.retitleSession(sessionId: String): String? =
    rename(JSONObject().put("sessionId", sessionId).put("ai", true))

private suspend fun AcpClient.rename(params: JSONObject): String? {
    val result = call("_litemiyu/session/rename", params)
    return decode("_litemiyu/session/rename") { resultObject("_litemiyu/session/rename", result).str("title") }
}

/** 改名的错误代号（`error.data.reason`）：一轮在跑（核心说「还在忙」）。 */
val RpcException.busy: Boolean get() = code == RpcException.INVALID_REQUEST && dataString("reason") == "busy"
