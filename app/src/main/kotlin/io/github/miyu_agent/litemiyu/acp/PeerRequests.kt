package io.github.miyu_agent.litemiyu.acp

/**
 * 核心发来、等应用回答的请求（[AcpEvent]，照到达的先后出现在事件流里）。现在的核心一种都不发：2026-12-05 起（主线 RM-1）不再发
 * session/request_permission，clitools 以后（核心 027f0ce）不再有问人的 ask_user、elicitation/create；万一来了照认不得的回「不支持的方法」。
 *
 * 每个只能回一次；回答的函数交回 true 表示发出去了。核心用 `$/cancel_request` 收回了的（取消、关会话），
 * [withdrawn] 变真、事件流里另有一条 [AcpEvent.RequestWithdrawn]，这时再回什么都不发（交回 false）。
 *
 * 上层必须回答：核心在会话线程上等着，不回答这一轮就停在那里。
 */
sealed class PeerRequest(internal val incoming: IncomingRequest) : AcpEvent {
    /** 核心起的编号，和 [AcpEvent.RequestWithdrawn.requestId] 对得上。 */
    val requestId: Any get() = incoming.id
    val method: String get() = incoming.method
    val withdrawn: Boolean get() = incoming.withdrawn

    /** 回一个 JSON-RPC 错误（不想回答、读不懂时）。 */
    suspend fun fail(code: Int, message: String): Boolean = incoming.fail(code, message)
}

/** 认不得的请求。上层要回答，一般回 [RpcException.METHOD_NOT_FOUND]。 */
class UnknownRequest internal constructor(incoming: IncomingRequest, val params: Any?) : PeerRequest(incoming) {
    suspend fun respond(result: Any?): Boolean = incoming.respond(result)

    override fun toString(): String = "UnknownRequest(id=$requestId, method=$method)"
}

/**
 * 把核心发来的请求读成有类型的。核心（clitools 以后）不再问人（没有 ask_user、elicitation/create），也不再要确认（2026-12-05 起不发
 * session/request_permission）：来什么都交 [UnknownRequest]，上层回「不支持的方法」，核心照出错办，这一轮不卡住。
 */
internal fun typedRequest(r: IncomingRequest): PeerRequest = UnknownRequest(r, r.params)
