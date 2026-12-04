package io.github.miyu_agent.litemiyu

import android.app.Activity
import android.os.Bundle
import android.widget.TextView
import java.io.File
import kotlin.concurrent.thread

/**
 * 只在 debug 包里：在应用自己的进程里（SELinux 的 untrusted_app 域，和核心一样）跑一个 sh 脚本，验证「Linux 环境」
 * （PRoot 加 Alpine）的那几道门槛。`adb shell run-as` 跑的命令在 runas_app 域里，规矩比应用宽（能执行数据目录里的文件），
 * 所以这类验证一定要从应用的进程里跑。
 *
 * 用法：`am start -n <包名>/.DebugShellActivity --es script <files 目录里的脚本的绝对路径>`。
 * 脚本由 `/system/bin/sh` 执行，环境变量多给三个：`LM_NATIVE`（nativeLibraryDir）、`LM_FILES`（files 目录的真实路径）、
 * `LM_CACHE`（缓存目录的真实路径）。标准输出和标准错误合在一起写进 `<脚本>.out`，结束后把退出码写进 `<脚本>.rc`。
 * 跑的时候这个页面一直开着（应用在前台）；`--ez background true` 时一启动就退到后台，看系统在后台怎么对待这些子进程。
 * 只认 files 目录里的脚本。清单里要求调用的一方有 DUMP 权限（adb 的 shell 有，普通应用拿不到）。
 */
class DebugShellActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val view = TextView(this)
        setContentView(view)
        val files = filesDir.canonicalFile
        val script = intent.getStringExtra("script")?.let { File(it).canonicalFile }
        if (script == null || !script.path.startsWith(files.path + "/") || !script.isFile) {
            view.text = "script must be a file under ${files.path}"
            return
        }
        view.text = "running ${script.name}"
        val out = File(script.path + ".out")
        val rc = File(script.path + ".rc")
        rc.delete()
        thread(name = "debug-shell") {
            val builder = ProcessBuilder("/system/bin/sh", script.path).redirectErrorStream(true)
            builder.environment().putAll(
                mapOf(
                    "LM_NATIVE" to applicationInfo.nativeLibraryDir,
                    "LM_FILES" to files.path,
                    "LM_CACHE" to cacheDir.canonicalPath,
                    "HOME" to files.path,
                    "TMPDIR" to cacheDir.canonicalPath,
                ),
            )
            builder.directory(files)
            val code = try {
                val process = builder.start()
                process.outputStream.close()
                out.outputStream().use { sink -> process.inputStream.copyTo(sink) }
                process.waitFor()
            } catch (e: Exception) {
                out.appendText("debug-shell: ${e}\n")
                -1
            }
            rc.writeText("$code\n")
            runOnUiThread { view.text = "${script.name} exited with $code" }
        }
        if (intent.getBooleanExtra("background", false)) moveTaskToBack(true)
    }
}
