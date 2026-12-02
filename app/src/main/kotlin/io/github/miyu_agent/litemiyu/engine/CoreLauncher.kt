package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.acp.LineTransport

/** 起一个核心。测试里换成接假对端的。 */
fun interface CoreLauncher {
    /**
     * 起核心，交回连着它标准输入输出的 [LineTransport]。核心退出时调 [onExit]（退出码，标准错误的最后几行）；在别的线程上调。
     * 起不来抛异常。
     */
    fun launch(onExit: (code: Int, stderrTail: List<String>) -> Unit): LineTransport
}
