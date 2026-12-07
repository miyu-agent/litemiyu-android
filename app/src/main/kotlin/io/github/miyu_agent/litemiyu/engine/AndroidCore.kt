package io.github.miyu_agent.litemiyu.engine

import android.os.Build
import io.github.miyu_agent.litemiyu.CoreProcess
import io.github.miyu_agent.litemiyu.CorePaths
import io.github.miyu_agent.litemiyu.acp.LineTransport
import io.github.miyu_agent.litemiyu.linux.LinuxSpec
import java.io.File
import io.github.miyu_agent.litemiyu.platform.AppLanguage

/**
 * 在设备上起核心：`liblitemiyu.so acp`，标准输出由 ACP 客户端自己拉（[CoreProcess] 的拉取模式）。标准错误记最后
 * [TAIL_LINES] 行，核心退出时交给 Engine 显示。环境变量在 [CorePaths.environment] 上加 `LITEMIYU_OS` 和核心认语言用的
 * `LANG`（[CoreLocale]，照起核心那一刻定下来的界面语言 [AppLanguage.current]）。[beforeLaunch] 在建好目录以后、起核心以前调（装随应用带来的技能）。
 */
class AndroidCore(private val paths: CorePaths, private val beforeLaunch: () -> Unit = {}) : CoreLauncher {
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
        beforeLaunch()
        val env = paths.environment() + ("LITEMIYU_OS" to "Android " + Build.VERSION.RELEASE) +
            CoreLocale.environment(AppLanguage.current.value) +
            // Linux 环境（docs/03 第八节）：命令怎么进去的规格和 run.sh 的路径；文件在不在、开没开由应用随时改，核心每条命令读一次
            LinuxSpec.environment(File(paths.files, "linux"))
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
