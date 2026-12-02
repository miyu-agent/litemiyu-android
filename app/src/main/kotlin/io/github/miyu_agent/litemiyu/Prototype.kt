package io.github.miyu_agent.litemiyu

import android.content.Context
import android.os.Build
import android.system.Os
import android.util.Log
import androidx.compose.runtime.mutableStateListOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException

/**
 * A2 验证原型的逻辑：每个按钮一件事，结果写进记录区，同时写进 logcat（标签 [TAG]），方便在电脑上取文字。
 * 这一页以后会被替换。记录区里是诊断输出（像终端的输出），用英文写在代码里；按钮上的字在资源里。
 *
 * @param listSharedStorage 「直接执行 sh」时是否列 /sdcard。默认不列（真机上不碰共享存储），只有测试脚本在模拟器上用启动参数打开。
 * @param forceStandIn 握手、新会话用 /system/bin/cat 当替身，不管核心在不在。用来单独验 [CoreProcess]。
 */
class Prototype(
    context: Context,
    private val listSharedStorage: Boolean,
    private val forceStandIn: Boolean,
) {
    val entries = mutableStateListOf<String>()

    private val app = context.applicationContext
    private val paths = CorePaths(File(app.applicationInfo.nativeLibraryDir), app.filesDir, app.cacheDir)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var acp: CoreProcess? = null
    private var nextId = 1

    private fun log(line: String) {
        entries.add(line)
        // logcat 一条最长约 4000 字节，长的分段写。
        var rest = line
        while (rest.length > LOGCAT_CHUNK) {
            Log.i(TAG, rest.substring(0, LOGCAT_CHUNK))
            rest = rest.substring(LOGCAT_CHUNK)
        }
        Log.i(TAG, rest)
    }

    /** 从任意线程写记录区。 */
    private fun post(line: String) {
        scope.launch { log(line) }
    }

    private fun listener(label: String) = object : CoreProcess.Listener {
        override fun onStdout(line: String) = post("$label< $line")
        override fun onStderr(line: String) = post("$label! $line")
        override fun onExit(code: Int) = post("$label exited with code $code")
    }

    fun environment() {
        scope.launch {
            val lines = withContext(Dispatchers.IO) { environmentLines() }
            log("== environment ==")
            lines.forEach(::log)
        }
    }

    private fun environmentLines(): List<String> {
        val info = app.applicationInfo
        val dir = File(info.nativeLibraryDir)
        val out = mutableListOf<String>()
        out += "nativeLibraryDir = ${dir.path} ${mode(dir)}"
        val files = dir.listFiles()
        if (files == null) {
            out += "  (cannot list the directory)"
        } else if (files.isEmpty()) {
            out += "  (empty)"
        } else {
            for (f in files.sortedBy { it.name }) {
                out += "  ${f.name} ${f.length()} bytes ${mode(f)} canExecute=${f.canExecute()}"
            }
        }
        out += "core ${paths.executable.path} exists=${paths.executable.isFile}"
        out += "SUPPORTED_ABIS = ${Build.SUPPORTED_ABIS.joinToString()}"
        out += "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}), targetSdk ${info.targetSdkVersion}"
        out += "device ${Build.MANUFACTURER} ${Build.MODEL}"
        out += "uid ${android.os.Process.myUid()}, pid ${android.os.Process.myPid()}"
        out += "SELinux context ${readSelinuxContext()}"
        out += "filesDir = ${app.filesDir.path}"
        return out
    }

    private fun mode(f: File): String = try {
        "mode=" + Integer.toOctalString(Os.stat(f.path).st_mode and 0xFFF)
    } catch (e: Exception) {
        "mode=? (${e.message})"
    }

    private fun readSelinuxContext(): String = try {
        File("/proc/self/attr/current").readText().trimEnd('\u0000', '\n')
    } catch (e: IOException) {
        "unreadable: ${e.message}"
    }

    fun runShell() {
        val script = if (listSharedStorage) {
            "id; echo \$PATH; ls /sdcard 2>&1 | head"
        } else {
            "id; echo \$PATH; uname -m"
        }
        log("== sh -c '$script' ==")
        start("sh", listOf("/system/bin/sh", "-c", script), emptyMap())
    }

    fun coreVersion() {
        log("== core version ==")
        if (!paths.executable.isFile) {
            log("core missing: ${paths.executable.path}")
            return
        }
        startCore("version", listOf("--version"))
    }

    fun handshake() {
        log("== handshake ==")
        ensureAcp() ?: return
        sendInitialize()
    }

    fun newSession() {
        log("== new session ==")
        val fresh = acp?.isRunning != true
        ensureAcp() ?: return
        if (fresh) sendInitialize()
        val params = JSONObject()
            .put("cwd", paths.work.path)
            .put("mcpServers", JSONArray())
        send(request("session/new", params))
    }

    fun stopCore() {
        val running = acp
        if (running == null || !running.isRunning) {
            log("core is not running")
            return
        }
        log("== stop core ==")
        running.close()
    }

    fun clear() = entries.clear()

    private fun sendInitialize() {
        val params = JSONObject()
            .put("protocolVersion", 1)
            .put(
                "clientCapabilities",
                JSONObject()
                    .put("fs", JSONObject().put("readTextFile", false).put("writeTextFile", false))
                    .put("terminal", false),
            )
            .put(
                "clientInfo",
                JSONObject().put("name", "litemiyu-android").put("title", "LiteMiyu Android").put("version", CLIENT_VERSION),
            )
        send(request("initialize", params))
    }

    private fun request(method: String, params: JSONObject): String =
        JSONObject()
            .put("jsonrpc", "2.0")
            .put("id", nextId++)
            .put("method", method)
            .put("params", params)
            .toString()

    private fun send(line: String) {
        val p = acp ?: return
        log("acp> $line")
        try {
            p.writeLine(line)
        } catch (e: IOException) {
            log("write failed: $e")
        }
    }

    /** 已有在运行的 ACP 进程就用它，没有就启动一个（核心不在或者要求替身时用 cat）。 */
    private fun ensureAcp(): CoreProcess? {
        acp?.takeIf { it.isRunning }?.let { return it }
        val useStandIn = forceStandIn || !paths.executable.isFile
        val started = if (useStandIn) {
            log(if (forceStandIn) "stand-in /system/bin/cat (requested by launch extra)" else "core missing, stand-in /system/bin/cat")
            start("acp", listOf("/system/bin/cat"), paths.environment())
        } else {
            startCore("acp", listOf("acp"))
        }
        acp = started
        return started
    }

    private fun startCore(label: String, args: List<String>): CoreProcess? = try {
        CoreProcess.core(paths, args, listener(label)).also { log("started ${paths.executable.path} ${args.joinToString(" ")}") }
    } catch (e: IOException) {
        log("start failed: $e")
        null
    }

    private fun start(label: String, command: List<String>, env: Map<String, String>): CoreProcess? = try {
        paths.prepare()
        CoreProcess.start(command, env, null, listener(label))
    } catch (e: IOException) {
        log("start failed: $e")
        null
    }

    fun close() {
        acp?.close()
        acp = null
        scope.cancel()
    }

    companion object {
        const val TAG = "LiteMiyuA2"
        private const val LOGCAT_CHUNK = 3000
        private const val CLIENT_VERSION = "0.0.1"
    }
}
