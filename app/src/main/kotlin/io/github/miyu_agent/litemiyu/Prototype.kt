package io.github.miyu_agent.litemiyu

import android.content.Context
import android.os.Build
import android.system.Os
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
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
 * @param fakePort 「配置假模型」用的端口的初始值（界面上能改）。假模型在电脑上，设备经 `adb reverse` 访问 127.0.0.1 的这个端口。
 */
class Prototype(
    context: Context,
    private val listSharedStorage: Boolean,
    private val forceStandIn: Boolean,
    fakePort: Int,
) {
    val entries = mutableStateListOf<String>()

    /** 「配置假模型」写进配置的端口，界面上的输入框改它。 */
    var port by mutableStateOf(fakePort.toString())

    private val app = context.applicationContext
    private val paths = CorePaths(File(app.applicationInfo.nativeLibraryDir), app.filesDir, app.cacheDir)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var acp: CoreProcess? = null

    /** [acp] 是真核心（不是 cat 替身）。替身只回显，不按 ACP 处理它的输出。 */
    private var acpIsCore = false
    private var nextId = 1

    /** 发出去、还没等到回答的请求：编号 → 回答到了以后做什么。只在主线程上读写。 */
    private val pending = mutableMapOf<Int, (JSONObject) -> Unit>()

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
        override fun onStdout(line: String) {
            scope.launch {
                log("$label< $line")
                if (label == "acp" && acpIsCore) received(line)
            }
        }
        override fun onStderr(line: String) = post("$label! $line")
        override fun onExit(code: Int) {
            scope.launch {
                log("$label exited with code $code")
                if (label == "acp") pending.clear()
            }
        }
    }

    /** 核心发来的一行：回答交给等着它的请求；核心的请求（要人确认的）当场回；通知只记下摘要。 */
    private fun received(line: String) {
        val msg = try {
            JSONObject(line)
        } catch (_: org.json.JSONException) {
            return
        }
        val method = msg.optString("method", "")
        val hasId = msg.has("id") && !msg.isNull("id")
        when {
            method.isEmpty() && hasId -> pending.remove(msg.optInt("id"))?.invoke(msg)
            method == "session/request_permission" && hasId -> allow(msg)
            method.isNotEmpty() && hasId -> {
                log("core asked for $method, which this prototype does not support")
                reply(msg.get("id"), null, JSONObject().put("code", -32601).put("message", "not supported"))
            }
            method == "session/update" -> log("update: ${updateSummary(msg.optJSONObject("params")?.optJSONObject("update"))}")
        }
    }

    private fun updateSummary(update: JSONObject?): String {
        if (update == null) return "(no update)"
        val kind = update.optString("sessionUpdate")
        val parts = mutableListOf(kind)
        for (key in listOf("toolCallId", "name", "status")) {
            update.optString(key).takeIf { it.isNotEmpty() }?.let { parts += "$key=$it" }
        }
        return parts.joinToString(" ")
    }

    /** 要人确认的一步：原型里一律选「允许」（优先 allow_once，没有就 allow_always），并记一行。 */
    private fun allow(msg: JSONObject) {
        val params = msg.optJSONObject("params")
        val options = params?.optJSONArray("options") ?: JSONArray()
        var chosen: String? = null
        for (kind in listOf("allow_once", "allow_always")) {
            for (i in 0 until options.length()) {
                val option = options.optJSONObject(i) ?: continue
                if (option.optString("kind") == kind) {
                    chosen = option.optString("optionId")
                    break
                }
            }
            if (chosen != null) break
        }
        val title = params?.optJSONObject("toolCall")?.optString("title").orEmpty()
        if (chosen == null) {
            log("permission asked for \"$title\" without an allow option; cancelled")
            reply(msg.get("id"), JSONObject().put("outcome", JSONObject().put("outcome", "cancelled")), null)
            return
        }
        log("permission asked for \"$title\"; answered $chosen")
        reply(
            msg.get("id"),
            JSONObject().put("outcome", JSONObject().put("outcome", "selected").put("optionId", chosen)),
            null,
        )
    }

    private fun reply(id: Any, result: JSONObject?, error: JSONObject?) {
        val out = JSONObject().put("jsonrpc", "2.0").put("id", id)
        if (error != null) out.put("error", error) else out.put("result", result ?: JSONObject())
        send(out.toString())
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

    /**
     * 往 LITEMIYU_HOME 写一份供应商配置：一家叫 fake 的 OpenAI Chat 兼容供应商，地址是 `http://127.0.0.1:<端口>/v1`，
     * 密钥是一个假的字符串（放在 secrets.toml，0600）。模型目录的地址指到没人听的本机端口，免得核心去网上取。
     * 核心每次 session/new 时现读配置，所以写完以后新开的会话就用它。
     */
    fun configureFake() {
        val number = port.trim().toIntOrNull()
        if (number == null || number !in 1..65535) {
            log("port must be a number between 1 and 65535, got \"$port\"")
            return
        }
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                try {
                    paths.prepare()
                    val dir = File(paths.litemiyuHome, "config")
                    if (!dir.isDirectory && !dir.mkdirs()) throw IOException("cannot create directory ${dir.path}")
                    writePrivate(File(dir, "secrets.toml"), "$FAKE_SECRET_NAME = \"$FAKE_KEY\"\n")
                    writePrivate(File(dir, "config.toml"), fakeConfig(number))
                    "wrote ${dir.path}/config.toml and secrets.toml (base_url http://127.0.0.1:$number/v1)"
                } catch (e: Exception) {
                    "configuring failed: $e"
                }
            }
            log("== configure fake model ==")
            log(result)
        }
    }

    private fun fakeConfig(port: Int): String = """
        |[providers.fake]
        |driver = "openai-chat"
        |base_url = "http://127.0.0.1:$port/v1"
        |key = { secret = "$FAKE_SECRET_NAME" }
        |
        |[providers.fake.models."m1"]
        |
        |[models]
        |chat = "fake/m1"
        |
        |[models.catalog]
        |url = "http://127.0.0.1:9/api.json"
        |""".trimMargin()

    /** 先建一个 0600 的临时文件写好，再改名替换，别人在任何时刻都看不到半份文件，也看不到权限放宽的文件。 */
    private fun writePrivate(file: File, text: String) {
        val tmp = File(file.parentFile, ".${file.name}.tmp")
        tmp.delete()
        if (!tmp.createNewFile()) throw IOException("cannot create ${tmp.path}")
        Os.chmod(tmp.path, PRIVATE_MODE)
        tmp.writeText(text, Charsets.UTF_8)
        if (!tmp.renameTo(file)) {
            tmp.delete()
            throw IOException("cannot replace ${file.path}")
        }
    }

    /** initialize（新起的核心才发）→ session/new → session/prompt 发 [TURN_PROMPT]，回答到了记下结束原因。 */
    fun runTurn() {
        log("== run one turn ==")
        val fresh = acp?.isRunning != true
        ensureAcp() ?: return
        val openSession = {
            val params = JSONObject().put("cwd", paths.work.path).put("mcpServers", JSONArray())
            send(request("session/new", params) { made ->
                val sessionId = made.optJSONObject("result")?.optString("sessionId").orEmpty()
                if (sessionId.isEmpty()) {
                    log("turn not started: session/new gave no session")
                } else {
                    val prompt = JSONArray().put(JSONObject().put("type", "text").put("text", TURN_PROMPT))
                    send(request("session/prompt", JSONObject().put("sessionId", sessionId).put("prompt", prompt)) { done ->
                        val stop = done.optJSONObject("result")?.optString("stopReason")
                        log(if (stop != null) "turn ended: stopReason=$stop" else "turn ended with an error: ${done.opt("error")}")
                    })
                }
            })
        }
        if (fresh) {
            sendInitialize { answer ->
                if (answer.has("result")) openSession() else log("turn not started: initialize failed")
            }
        } else {
            openSession()
        }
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

    private fun sendInitialize(then: ((JSONObject) -> Unit)? = null) {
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
        send(request("initialize", params, then))
    }

    /** 一条请求的文字。给了 [then] 就在回答到了时（主线程上）调用它。 */
    private fun request(method: String, params: JSONObject, then: ((JSONObject) -> Unit)? = null): String {
        val id = nextId++
        if (then != null) pending[id] = then
        return JSONObject()
            .put("jsonrpc", "2.0")
            .put("id", id)
            .put("method", method)
            .put("params", params)
            .toString()
    }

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
        acpIsCore = !useStandIn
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
        const val DEFAULT_FAKE_PORT = 18931
        private const val FAKE_SECRET_NAME = "fake-model"
        private const val FAKE_KEY = "placeholder-not-a-real-key"
        private const val PRIVATE_MODE = 0x180 // 0600
        private const val TURN_PROMPT = "ANDROID-A2：请跑一下命令，再写一个文件读回来。"
        private const val LOGCAT_CHUNK = 3000
        private const val CLIENT_VERSION = "0.0.1"
    }
}
