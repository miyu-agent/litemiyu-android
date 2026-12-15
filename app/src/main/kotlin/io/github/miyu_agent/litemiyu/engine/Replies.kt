package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.acp.AcpEvent
import io.github.miyu_agent.litemiyu.acp.RpcException
import io.github.miyu_agent.litemiyu.acp.UnknownRequest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * 核心问应用的请求。现在的核心一种都不发：2026-12-05 起不再要确认（session/request_permission），核心 027f0ce（clitools）起不再问人
 * （ask_user、elicitation/create 删了）。万一来了照认不得的回「不支持的方法」，核心照出错办，这一轮不卡住。只在 Engine 的线程上调。
 */
internal class Replies(private val scope: CoroutineScope, private val log: (String) -> Unit) {
    fun arrived(event: AcpEvent) {
        when (event) {
            is UnknownRequest -> scope.launch {
                event.fail(RpcException.METHOD_NOT_FOUND, "method not supported: ${event.method}")
            }
            else -> log("unexpected event $event")
        }
    }
}
