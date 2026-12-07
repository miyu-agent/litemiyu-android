package io.github.miyu_agent.litemiyu.acp

import org.json.JSONArray
import org.json.JSONObject

// 往子代理说话、打断它这一轮（docs/01 第三十节，核心 AD-83 起，能力号 `_meta.litemiyu.agents` = 2；只编进 Android 的核心）。
// `sessionId` 都是主会话（派它的那个会话）的编号，`job` 是列表里的编号（孙辈写 `j1.1`）。

object AgentTalkApi {
    const val SAY = "_litemiyu/session/agents/say"
    const val INTERRUPT = "_litemiyu/session/agents/interrupt"

    /** 有 [SAY]、[INTERRUPT] 和列表里 `talkable` 的能力号。 */
    const val VERSION = 2
}

/**
 * 往子代理 [job] 说一句 [text]（只发字：约定里图不发）。核心当场回、不等它答；它这一轮在跑的排进它的队，下一次请求带上，闲着的叫起来开一轮。
 * 出错抛 [RpcException]：停了、叫不起来、以前的运行里派的是 [agentStopped]。
 */
suspend fun AcpClient.sayToAgent(sessionId: String, job: String, text: String) {
    val prompt = JSONArray().put(JSONObject().put("type", "text").put("text", text))
    call(AgentTalkApi.SAY, JSONObject().put("sessionId", sessionId).put("job", job).put("prompt", prompt))
}

/** 打断子代理 [job] 在跑的这一轮（不停掉它，之后照样能说话）：交回打断了没有（闲着的、停了的是 false，核心什么都不做）。 */
suspend fun AcpClient.interruptAgent(sessionId: String, job: String): Boolean {
    val params = JSONObject().put("sessionId", sessionId).put("job", job)
    return decode(AgentTalkApi.INTERRUPT) { resultObject(AgentTalkApi.INTERRUPT, call(AgentTalkApi.INTERRUPT, params)).bool("interrupted") == true }
}

/** 往里说话时它已经停了、叫不起来、是以前的运行里派的（`-32600`，`data.reason` 是 `session_stopped`）：不能再说话。 */
val RpcException.agentStopped: Boolean
    get() = dataString("reason") == "session_stopped"
