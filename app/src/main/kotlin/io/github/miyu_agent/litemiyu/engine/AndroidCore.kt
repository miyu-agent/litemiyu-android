package io.github.miyu_agent.litemiyu.engine

import android.os.Build
import io.github.miyu_agent.litemiyu.CoreProcess
import io.github.miyu_agent.litemiyu.CorePaths
import io.github.miyu_agent.litemiyu.acp.LineTransport

/**
 * 在设备上起核心：`liblitemiyu.so acp`，标准输出由 ACP 客户端自己拉（[CoreProcess] 的拉取模式）。标准错误记最后
 * [TAIL_LINES] 行，核心退出时交给 Engine 显示。环境变量在 [CorePaths.environment] 上加 `LITEMIYU_OS`。
 */
class AndroidCore(private val paths: CorePaths) : CoreLauncher {
    override fun launch(onExit: (code: Int, stderrTail: List<String>) -> Unit): LineTransport {
        val tail = ArrayDeque<String>()
        val listener = object : CoreProcess.Listener {
            override fun onStderr(line: String) {
                synchronized(tail) {
                    tail.addLast(line)
                    while (tail.size > TAIL_LINES) tail.removeFirst()
                }
            }

            override fun onExit(code: Int) {
                onExit(code, synchronized(tail) { tail.toList() })
            }
        }
        paths.prepare()
        val env = paths.environment() + ("LITEMIYU_OS" to "Android " + Build.VERSION.RELEASE)
        return CoreProcess.start(
            listOf(paths.executable.path, "acp"),
            env,
            paths.home,
            listener,
            "core",
            pullStdout = true,
        )
    }

    companion object {
        const val TAIL_LINES = 20
    }
}
