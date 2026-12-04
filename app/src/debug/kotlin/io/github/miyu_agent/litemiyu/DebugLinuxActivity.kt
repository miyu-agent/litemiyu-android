package io.github.miyu_agent.litemiyu

import android.app.Activity
import android.os.Bundle
import android.widget.TextView
import io.github.miyu_agent.litemiyu.linux.AndroidLinux
import io.github.miyu_agent.litemiyu.linux.Cancel
import io.github.miyu_agent.litemiyu.linux.DistroStatus
import io.github.miyu_agent.litemiyu.linux.InstallProgress
import io.github.miyu_agent.litemiyu.linux.InstallResult
import java.io.File
import java.io.PrintWriter
import kotlin.concurrent.thread

/**
 * 只在 debug 包里：在设备上试「Linux 环境」的安装逻辑（界面还没做）。
 *
 * 用法：`am start -n <包名>/.DebugLinuxActivity --es action install|delete|state|use [--es id <编号>]`
 * （state 不用编号）。在后台线程跑，过程和结果写进 `files/h58/linux-<action>.log`，结束后把退出码写进 `.rc`
 * （0 成功、1 失败、2 参数不对）。跑的时候这个页面一直开着。清单里要求调用的一方有 DUMP 权限（adb 的 shell 有，普通应用拿不到）。
 */
class DebugLinuxActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val view = TextView(this)
        setContentView(view)
        val action = intent.getStringExtra("action") ?: ""
        val id = intent.getStringExtra("id")
        val dir = File(filesDir.canonicalFile, "h58").apply { mkdirs() }
        val name = if (action.matches(Regex("[a-z]+"))) action else "bad"
        val log = File(dir, "linux-$name.log")
        val rc = File(dir, "linux-$name.rc")
        rc.delete()
        view.text = "linux $action ${id ?: ""}"
        thread(name = "debug-linux") {
            val code = PrintWriter(log.outputStream().bufferedWriter(Charsets.UTF_8), true).use { out ->
                try {
                    run(action, id, out)
                } catch (e: Exception) {
                    out.println("error: $e")
                    1
                }
            }
            rc.writeText("$code\n")
            runOnUiThread { view.text = "linux $action exited with $code" }
        }
    }

    private fun run(action: String, id: String?, out: PrintWriter): Int {
        val linux = AndroidLinux(this)
        out.println("abis=${linux.abis} dir=${linux.layout.dir}")
        if (action != "state" && (id == null || linux.table[id] == null)) {
            out.println("need --es id <one of ${linux.table.distros.joinToString { it.id }}>")
            return 2
        }
        when (action) {
            "state" -> state(linux, out)
            "install" -> return install(linux, id!!, out)
            "delete" -> linux.store.delete(id!!).also { out.println("deleted $id") }
            "use" -> linux.store.setActive(id!!).also { out.println("active=$id") }
            else -> {
                out.println("action must be install, delete, state or use")
                return 2
            }
        }
        return 0
    }

    private fun state(linux: AndroidLinux, out: PrintWriter) {
        for (s in linux.store.list()) {
            val status = when (val st = s.status) {
                DistroStatus.NotInstalled -> "not installed"
                is DistroStatus.Partial -> "partial ${st.bytes}/${st.total}"
                is DistroStatus.Ready -> "installed ${st.installed.version} ${st.bytes} bytes at ${st.installed.installedAt}"
            }
            out.println("${s.distro.id}${if (s.active) " (active)" else ""}: $status")
        }
        val active = linux.store.active() ?: return
        val launch = linux.command.build(linux.layout.root(active), linux.table[active]!!, listOf("/bin/sh", "-c", "uname -a"))
        out.println("argv=${launch.argv}")
        out.println("env=${launch.environment}")
    }

    private fun install(linux: AndroidLinux, id: String, out: PrintWriter): Int {
        val dns = linux.dnsServers()
        out.println("dns=$dns")
        val started = System.nanoTime()
        var lastStage = ""
        var lastMillis = 0L
        val result = linux.installer.install(id, null, { p ->
            // 每个阶段的第一条、之后每秒最多一条，别把日志写爆。
            val stage = p.javaClass.simpleName
            val nowMillis = (System.nanoTime() - started) / 1_000_000
            if (stage != lastStage || nowMillis - lastMillis >= 1000) {
                lastStage = stage
                lastMillis = nowMillis
                out.println("[${nowMillis} ms] " + when (p) {
                    is InstallProgress.Download -> "download ${p.done}/${p.total}"
                    is InstallProgress.Unpack -> "unpack ${p.entries} entries ${p.bytes}/${p.expectedBytes} bytes"
                    InstallProgress.Finish -> "finish"
                })
            }
        }, Cancel(), dns)
        val millis = (System.nanoTime() - started) / 1_000_000
        return when (result) {
            is InstallResult.Done -> {
                out.println("[$millis ms] installed ${result.installed.version} sha256=${result.installed.sha256}")
                0
            }
            is InstallResult.Failed -> {
                out.println("[$millis ms] failed ${result.kind}: ${result.detail}")
                1
            }
        }
    }
}
