package io.github.miyu_agent.litemiyu.acp

/**
 * 核心主动交给应用的事，照读到的先后排成一条流（[AcpClient.events]）。
 *
 * 除了核心发来的通知和请求，流里还有客户端自己放的两种标记，放在对应回答到达的那个位置上：
 * [PromptFinished]（这一轮的最后一个字在它前面）、[ReplayFinished]（载入会话重放的历史在它前面）。
 */
sealed interface AcpEvent {
    /** 一条 `session/update`。 */
    data class Update(val sessionId: String, val update: SessionUpdate) : AcpEvent

    /** 核心收回了它问应用的请求 [requestId]（`$/cancel_request`）。对应的 [PeerRequest.withdrawn] 已经是真。 */
    data class RequestWithdrawn(val requestId: Any?) : AcpEvent

    /** 认不得的通知，或者 `session/update` 本身缺了 sessionId、update（[params] 原样）。 */
    data class UnknownNotification(val method: String, val params: Any?) : AcpEvent

    /**
     * session/prompt 的回答到了：[stopReason] 是停下的原因；这一轮出错时它是 null，[error] 是核心回的错误（核心带
     * `data.class`，见 [RpcException.dataString]）。注意 [SessionUpdate.UsageUpdate] 在它后面才到。
     *
     * 后台命令、子代理的回报会让核心自己开一轮（没有 session/prompt），那种轮没有这个标记（有 [Woke]）。
     * [turn] 是核心给这一轮的轮号（回答或者错误的 `_meta.litemiyu.turn`；斜杠命令、没记下来的、旧的核心没有）。
     */
    data class PromptFinished(val sessionId: String, val stopReason: StopReason?, val error: RpcException?, val turn: Long? = null) : AcpEvent

    /** 核心自己开的一轮开始、结束了（`_litemiyu/session/woke`）。 */
    data class Woke(val sessionId: String, val note: WokeNote) : AcpEvent

    /** 重试的进度（`_litemiyu/session/retry`）。 */
    data class Retry(val sessionId: String, val note: RetryNote) : AcpEvent

    /** 一个会话的后台命令、子代理的列表变了（`_litemiyu/session/jobs`，docs/01 第十一节）：整份列表。 */
    data class Jobs(val sessionId: String, val note: JobsNote) : AcpEvent

    /**
     * 会话换了预设（`_litemiyu/session/preset` 的通知，docs/01 第二十六节）：[preset] 是换成的，[said] 是正文那一行旁白。钉着的预设在设置里
     * 被改了、被删了（`_litemiyu/session/preset/state`，第二十九节）也是它，[said] 是 null（正文里不画）。
     */
    data class PresetChanged(val sessionId: String, val preset: SessionPreset, val said: String?) : AcpEvent

    /** 一个会话的循环、定时触发变了（`_litemiyu/session/loop`，docs/01 第二十节）：[loop] 是 null 的没有了。 */
    data class Loop(val sessionId: String, val loop: LoopState?) : AcpEvent

    /** 核心给人看的一句提示（`_litemiyu/session/notice`，docs/01 第二十三节）。 */
    data class Notice(val sessionId: String, val notice: CoreNotice) : AcpEvent

    /** session/load 的回答到了：重放的历史都在它前面。 */
    data class ReplayFinished(val sessionId: String) : AcpEvent

    /**
     * 排在这里以前读到的都交出去了（[AcpClient.caughtUp]）：收事件的那一头处理到这一条时 [done]。请求的回答不走事件流、到了当场交给等它的，
     * 会比核心在它前面发的通知先到上层；要照「前面的都到了」办的（切进去看子代理：核心先重放再回答）等这一条。
     */
    class CaughtUp(val done: kotlinx.coroutines.CompletableDeferred<Unit>) : AcpEvent

    /** 连接断了（核心退出、管道断了、我们关了）。这是流里的最后一条，之后流结束。[cause] 是读的一头碰到的错误。 */
    data class Disconnected(val cause: Throwable?) : AcpEvent
}
