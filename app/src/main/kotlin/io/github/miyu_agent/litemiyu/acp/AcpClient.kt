package io.github.miyu_agent.litemiyu.acp

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.consumeAsFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.Closeable
import kotlin.coroutines.CoroutineContext

/**
 * 和核心说 ACP 的客户端：请求是挂起函数，核心主动交来的（通知、请求）在 [events] 里。
 *
 * **事件流和背压**：读线程把读到的东西放进一条无界的队列，自己从不等上层；[events] 照读到的先后交出，不丢、不乱序。
 * 核心出字快、界面收得慢时，没收的事件攒在内存里（攒多少就是那些消息本身的大小），核心那一头不会被卡住。
 * 不用有界队列的原因：session/load 把历史重放完才回答，上层若等 [loadSession] 返回以后才去收事件，有界队列满了读线程就
 * 停下，回答永远读不到，两头死等。
 *
 * [events] 只能收一次（第二次收会抛 IllegalStateException），从构造起就在攒，晚一点开始收也不会漏。连接断了以后流里最后
 * 一条是 [AcpEvent.Disconnected]，然后流结束。
 *
 * 请求的回答由读线程直接交给在等的挂起函数，不经过事件流，所以收事件的协程里也可以发请求、等回答。
 *
 * @param log 坏行、对不上编号的回答之类的记录（不含密钥：这一层从不记发出去的内容）。在读线程上调，不能阻塞。
 */
class AcpClient(
    transport: LineTransport,
    private val log: (String) -> Unit = {},
    io: CoroutineContext = Dispatchers.IO,
) : Closeable {
    private val queue = Channel<AcpEvent>(Channel.UNLIMITED)

    /** 核心主动交来的事，照到达的先后。只能收一次。 */
    val events: Flow<AcpEvent> = queue.consumeAsFlow()

    private val rpc = JsonRpc(transport, Handler(), log, io)

    /** 设置扩展方法（核心在握手时声明了 [AgentCapabilities.settingsVersion] 才能用）。 */
    val settings = SettingsApi(this)

    /** 分段载入的扩展方法（核心在握手时声明了 [AgentCapabilities.historyVersion] 才能用）。 */
    val history = HistoryApi(this)

    init {
        rpc.start()
    }

    val isClosed: Boolean get() = rpc.isClosed

    /** 握手。核心在这之前的任何请求都回 -32600。 */
    suspend fun initialize(
        clientInfo: Implementation,
        capabilities: ClientCapabilities = ClientCapabilities(),
        protocolVersion: Int = PROTOCOL_VERSION,
    ): InitializeResult {
        val params = JSONObject()
            .put("protocolVersion", protocolVersion)
            .put("clientCapabilities", capabilities.toJson())
            .put("clientInfo", clientInfo.toJson())
        val result = rpc.request("initialize", params)
        return decode("initialize") { InitializeResult.parse(resultObject("initialize", result)) }
    }

    /**
     * 新建会话。[cwd] 得是设备上已经在的绝对路径。核心回答以后另发一条 available_commands_update。[preset] 给了的用这个预设（`_meta.litemiyu.preset`，
     * 核心带 `presets` 能力号时才给，docs/01 第二十五节；没有这个预设回 -32602、`unknown_preset`，什么都不建）。
     */
    suspend fun newSession(cwd: String, mcpServers: JSONArray = JSONArray(), preset: String? = null): OpenedSession {
        val params = JSONObject().put("cwd", cwd).put("mcpServers", mcpServers)
        if (preset != null) params.put("_meta", JSONObject().put("litemiyu", JSONObject().put("preset", preset)))
        return decode("session/new") {
            val o = resultObject("session/new", rpc.request("session/new", params))
            OpenedSession(need(o.str("sessionId"), "sessionId"), ConfigOption.parseList(o.arr("configOptions")), o)
        }
    }

    /**
     * 载入磁盘上的会话：核心先把历史一条条重放成 [AcpEvent.Update]（你说过的话是 [SessionUpdate.UserMessageChunk]），
     * 再回答；事件流里重放的最后一条后面紧跟 [AcpEvent.ReplayFinished]。给了 [replay] 的只重放最近几轮（核心带 `history` 时），
     * 回答里有 [OpenedSession.history]。
     */
    suspend fun loadSession(sessionId: String, cwd: String, mcpServers: JSONArray = JSONArray(), replay: Replay? = null): OpenedSession =
        open("session/load", sessionId, cwd, mcpServers, replay?.let { JSONObject().put("litemiyu", JSONObject().put("replay", it.toJson())) }) { result ->
            if (result.isSuccess) queue.trySend(AcpEvent.ReplayFinished(sessionId))
        }

    /**
     * 等到现在为止读到的通知都交给收事件的那一头处理完（[AcpEvent.CaughtUp]）：在一个请求的回答到了以后调，核心在回答前面发的通知
     * 这时都已经在队列里了。收事件的那一头没在收（换了核心）、连接断了的最多等 [CAUGHT_UP_MS]。
     */
    suspend fun caughtUp() {
        val done = kotlinx.coroutines.CompletableDeferred<Unit>()
        if (queue.trySend(AcpEvent.CaughtUp(done)).isSuccess) kotlinx.coroutines.withTimeoutOrNull(CAUGHT_UP_MS) { done.await() }
    }

    /** 接上磁盘上的会话，不重放。 */
    suspend fun resumeSession(sessionId: String, cwd: String, mcpServers: JSONArray = JSONArray()): OpenedSession =
        open("session/resume", sessionId, cwd, mcpServers, null, null)

    private suspend fun open(
        method: String,
        sessionId: String,
        cwd: String,
        mcpServers: JSONArray,
        meta: JSONObject?,
        onArrival: ((Result<Any?>) -> Unit)?,
    ): OpenedSession {
        val params = JSONObject().put("sessionId", sessionId).put("cwd", cwd).put("mcpServers", mcpServers)
        if (meta != null) params.put("_meta", meta)
        return decode(method) {
            val o = resultObject(method, rpc.request(method, params, onArrival))
            OpenedSession(sessionId, ConfigOption.parseList(o.arr("configOptions")), o)
        }
    }

    /** 关掉会话（停下在做的事、放掉占的东西），磁盘上的还在。关过的、没有的也算成功。 */
    suspend fun closeSession(sessionId: String) {
        rpc.request("session/close", JSONObject().put("sessionId", sessionId))
    }

    /** 删掉磁盘上的会话。没有的也算成功；别处开着的回 -32603。 */
    suspend fun deleteSession(sessionId: String) {
        rpc.request("session/delete", JSONObject().put("sessionId", sessionId))
    }

    /** 列会话，最近有动静的在前；给了 [cwd] 的只列那个工作目录的。 */
    suspend fun listSessions(cwd: String? = null, cursor: String? = null): SessionList {
        val params = jsonOf("cwd" to cwd, "cursor" to cursor)
        return decode("session/list") {
            val o = resultObject("session/list", rpc.request("session/list", params))
            SessionList(
                need(o.arr("sessions"), "sessions").objects().mapNotNull(SessionInfo::parse),
                o.str("nextCursor"),
            )
        }
    }

    /**
     * 说一句，挂起到这一轮结束，交回停下的原因。这一轮出错抛 [RpcException]（核心带 `data.class`）。
     * 回答到达时事件流里放一个 [AcpEvent.PromptFinished]。
     *
     * 要打断这一轮用 [cancel]（这个函数照常等到核心回 [StopReason.CANCELLED]）。取消调用这个函数的协程也能打断（发
     * `$/cancel_request`），但核心之后的回答对不上了，事件流里不会有 [AcpEvent.PromptFinished]。
     */
    suspend fun prompt(sessionId: String, prompt: List<ContentBlock>): StopReason {
        val onArrival: (Result<Any?>) -> Unit = { arrived ->
            val event = arrived.fold(
                { AcpEvent.PromptFinished(sessionId, (it as? JSONObject)?.str("stopReason")?.let(::StopReason), null, turnOf(it as? JSONObject)) },
                { AcpEvent.PromptFinished(sessionId, null, it as? RpcException, turnOf((it as? RpcException)?.data as? JSONObject)) },
            )
            queue.trySend(event)
        }
        val files = prompt.filterIsInstance<ContentBlock.ImageFile>()
        val result = if (files.isEmpty()) {
            rpc.request("session/prompt", JSONObject().put("sessionId", sessionId).put("prompt", jsonArrayOf(prompt.map { it.toJson() })), onArrival)
        } else {
            // 带本机文件的图：发之前先都打开（打不开的抛出，一个字都不写），再边读边写这一行（[ContentBlock.ImageFile.writeJson]）
            val inputs = openAll(files)
            try {
                rpc.requestStreamed("session/prompt", { w -> writePrompt(w, sessionId, prompt, inputs) }, onArrival)
            } finally {
                inputs.values.forEach(::closeQuietly)
            }
        }
        return decode("session/prompt") {
            StopReason(need(resultObject("session/prompt", result).str("stopReason"), "stopReason"))
        }
    }

    private fun openAll(files: List<ContentBlock.ImageFile>): Map<ContentBlock.ImageFile, java.io.InputStream> {
        val out = LinkedHashMap<ContentBlock.ImageFile, java.io.InputStream>()
        try {
            for (f in files) out[f] = java.io.FileInputStream(f.path)
        } catch (e: java.io.IOException) {
            out.values.forEach(::closeQuietly)
            throw e
        }
        return out
    }

    private fun closeQuietly(input: java.io.InputStream) {
        try {
            input.close()
        } catch (_: java.io.IOException) {
            // 读的一头，关不上也不要紧
        }
    }

    private fun writePrompt(w: java.io.Writer, sessionId: String, prompt: List<ContentBlock>, inputs: Map<ContentBlock.ImageFile, java.io.InputStream>) {
        w.write("{\"sessionId\":")
        w.write(JSONObject.quote(sessionId))
        w.write(",\"prompt\":[")
        prompt.forEachIndexed { k, b ->
            if (k > 0) w.write(",")
            val input = (b as? ContentBlock.ImageFile)?.let { inputs[it] }
            if (b is ContentBlock.ImageFile && input != null) {
                b.writeJson(w, input)?.let { log("image ${b.path} read failed midway: ${it.javaClass.simpleName}") }
            } else {
                w.write(b.toJson().toString())
            }
        }
        w.write("]}")
    }

    /** 打断这个会话在答的那一句（通知，没有回答）。核心随后照常回那一句的 prompt，停下的原因是 cancelled。 */
    suspend fun cancel(sessionId: String) {
        rpc.notify("session/cancel", JSONObject().put("sessionId", sessionId))
    }

    /** 换一个 select 配置项（[ConfigOption.MODEL]、[ConfigOption.EFFORT]），交回换完以后的整份。值不对回 -32602。 */
    suspend fun setConfigOption(sessionId: String, configId: String, value: String): List<ConfigOption> =
        setOption(JSONObject().put("sessionId", sessionId).put("configId", configId).put("value", value))

    /** 换一个开关配置项（规范；核心现在没有开关项，会回 -32602）。 */
    suspend fun setConfigOption(sessionId: String, configId: String, value: Boolean): List<ConfigOption> =
        setOption(
            JSONObject().put("sessionId", sessionId).put("configId", configId).put("type", "boolean").put("value", value),
        )

    private suspend fun setOption(params: JSONObject): List<ConfigOption> = decode("session/set_config_option") {
        val o = resultObject("session/set_config_option", rpc.request("session/set_config_option", params))
        ConfigOption.parseList(need(o.arr("configOptions"), "configOptions"))
    }

    /**
     * 撤回会话 [sessionId] 的第 [turn] 轮和它后面的（[turn] 是 null：最后一轮），docs/01「撤回一轮」。出错抛 [RpcException]
     * （`data.reason`：busy、nothing_to_revert、unknown_turn、internal）。
     */
    suspend fun undo(sessionId: String, turn: Long?): UndoResult {
        val params = JSONObject().put("sessionId", sessionId)
        if (turn != null) params.put("turn", turn)
        return decode(UNDO) { UndoResult.parse(resultObject(UNDO, rpc.request(UNDO, params))) }
    }

    /** 恢复最近一次撤回（docs/01 第九节）：交回恢复的那一轮的轮号、还能不能再恢复一次。 */
    suspend fun restore(sessionId: String): RestoreResult {
        val params = JSONObject().put("sessionId", sessionId)
        return decode(RESTORE) {
            val o = resultObject(RESTORE, rpc.request(RESTORE, params))
            RestoreResult(o.long("turn"), o.bool("more") == true)
        }
    }

    /** 发任意请求，交回原样的 result（给这里还没做类型的扩展方法用）。 */
    suspend fun call(method: String, params: JSONObject?): Any? = rpc.request(method, params)

    /** 关掉连接（核心的标准输入随之关上，它会自己收尾退出）。 */
    override fun close() = rpc.close()

    private inner class Handler : JsonRpc.Handler {
        override fun onNotification(method: String, params: Any?) {
            val event = when (method) {
                "session/update" -> {
                    val p = params as? JSONObject
                    val sessionId = p?.str("sessionId")
                    val update = p?.obj("update")
                    if (sessionId != null && update != null) {
                        AcpEvent.Update(sessionId, SessionUpdate.parse(update))
                    } else {
                        AcpEvent.UnknownNotification(method, params)
                    }
                }
                JobsApi.NOTE -> {
                    val p = params as? JSONObject
                    val sid = p?.str("sessionId")
                    if (sid != null) AcpEvent.Jobs(sid, JobsNote(p.str("changed"), JobList.parse(p))) else AcpEvent.UnknownNotification(method, params)
                }
                LoopApi.NOTE -> {
                    val p = params as? JSONObject
                    val sid = p?.str("sessionId")
                    // `loop` 是 null 的是没有了；形状不对的也当没有（[LoopState.parse]）
                    if (sid != null && p.has("loop")) AcpEvent.Loop(sid, LoopState.parse(p.optJSONObject("loop"))) else AcpEvent.UnknownNotification(method, params)
                }
                PresetsApi.NOTE -> {
                    val p = params as? JSONObject
                    val sid = p?.str("sessionId")
                    val preset = p?.obj("preset")?.let(SessionPreset::parse)
                    if (sid != null && preset != null) AcpEvent.PresetChanged(sid, preset, p.str("said")?.takeIf { it.isNotBlank() }) else AcpEvent.UnknownNotification(method, params)
                }
                // 钉着的预设在设置里被改了、被删了（docs/01 第二十九节第 7 小节）：只换「这个会话」里那一行，正文里不画（said 一律 null）
                PresetsApi.STATE -> {
                    val p = params as? JSONObject
                    val sid = p?.str("sessionId")
                    val preset = p?.obj("preset")?.let(SessionPreset::parse)
                    if (sid != null && preset != null) AcpEvent.PresetChanged(sid, preset, said = null) else AcpEvent.UnknownNotification(method, params)
                }
                LoopApi.NOTICE -> {
                    val p = params as? JSONObject
                    val sid = p?.str("sessionId")
                    val text = p?.str("text")
                    if (sid != null && !text.isNullOrBlank()) AcpEvent.Notice(sid, CoreNotice(p.str("key").orEmpty(), text)) else AcpEvent.UnknownNotification(method, params)
                }
                JsonRpc.CANCEL_REQUEST -> AcpEvent.RequestWithdrawn((params as? JSONObject)?.raw("requestId"))
                WOKE, RETRY -> {
                    val p = params as? JSONObject
                    val sid = p?.str("sessionId")
                    val woke = if (method == WOKE) p?.let(WokeNote::parse) else null
                    val retry = if (method == RETRY) p?.let(RetryNote::parse) else null
                    when {
                        sid != null && woke != null -> AcpEvent.Woke(sid, woke)
                        sid != null && retry != null -> AcpEvent.Retry(sid, retry)
                        else -> AcpEvent.UnknownNotification(method, params)
                    }
                }
                else -> AcpEvent.UnknownNotification(method, params)
            }
            queue.trySend(event)
        }

        override fun onRequest(request: IncomingRequest) {
            queue.trySend(typedRequest(request))
        }

        override fun onClosed(cause: Throwable?) {
            queue.trySend(AcpEvent.Disconnected(cause))
            queue.close()
        }
    }

    companion object {
        const val PROTOCOL_VERSION = 1
        const val UNDO = "_litemiyu/session/undo"
        const val RESTORE = "_litemiyu/session/restore"
        const val WOKE = "_litemiyu/session/woke"
        const val RETRY = "_litemiyu/session/retry"
    }
}

/** 核心的回答形状不对（缺了必需的格子、不是对象）。 */
class UnexpectedResponseException(val method: String, detail: String) :
    Exception("unexpected response to $method: $detail")

internal fun resultObject(method: String, result: Any?): JSONObject =
    result as? JSONObject ?: throw UnexpectedResponseException(method, "result is not an object")

internal inline fun <T> decode(method: String, block: () -> T): T = try {
    block()
} catch (e: Malformed) {
    throw UnexpectedResponseException(method, e.message ?: "malformed")
}

/** [AcpClient.caughtUp] 最多等多久（毫秒）。 */
private const val CAUGHT_UP_MS = 2_000L
