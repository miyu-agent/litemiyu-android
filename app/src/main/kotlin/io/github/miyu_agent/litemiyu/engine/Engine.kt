package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.acp.AvailableCommand
import io.github.miyu_agent.litemiyu.acp.AcpClient
import io.github.miyu_agent.litemiyu.acp.AcpEvent
import io.github.miyu_agent.litemiyu.acp.ConnectionClosedException
import io.github.miyu_agent.litemiyu.acp.Implementation
import io.github.miyu_agent.litemiyu.acp.RpcException
import io.github.miyu_agent.litemiyu.acp.SessionInfo
import io.github.miyu_agent.litemiyu.acp.SessionUpdate
import io.github.miyu_agent.litemiyu.acp.StopReason
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * 应用和核心之间唯一的一层（docs/02 第二节）：起核心、握手、开会话、发话、取消、换模型，把核心发来的事收成页面要的状态。
 * 进程里只有一个，由 Application 持有，不随页面重建。
 *
 * 线程：所有状态只在 [dispatcher]（一条线程）上改；页面在主线程上调这里的方法，方法把活交给那条线程，马上返回。
 * 页面只读 [core]、[open]、[pending]、[sessions] 这几个 StateFlow。
 *
 * 流式：核心一段一段发字，并进 [Transcript]；最多每 [THROTTLE_MS] 毫秒向 [open] 交一次新的状态（[Throttle]）。
 *
 * @param workDir 新会话的工作目录（[WorkDirs]）。
 * @param resolveDir 人填的工作目录换成真实路径（[WorkDirs.resolve]）。
 * @param wallClock 墙上时间（毫秒），脚注的时刻、每一步的用时。
 * @param monoClock 单调时钟（毫秒），节流用。
 * @param realtime 开机以来的时钟（毫秒，冻住、深睡都照走；Android 上是 `SystemClock.elapsedRealtime`），察觉被冻住（[FreezeWatch]）用。
 * @param isForeground 应用在不在前台（别的线程上读）。
 * @param readFile 读一个本机文件的全部字节（发图时编 base64）。
 * @param discard 不再显示的图片文件（发出去的话里的图；换会话、清空列表时）交给它删掉。
 */
class Engine(
    private val launcher: CoreLauncher,
    internal val workDir: () -> String,
    internal val resolveDir: (String) -> String = { it },
    private val clientInfo: Implementation,
    internal val dispatcher: CoroutineDispatcher = Dispatchers.Default.limitedParallelism(1),
    private val wallClock: () -> Long = System::currentTimeMillis,
    monoClock: () -> Long = { System.nanoTime() / 1_000_000 },
    internal val log: (String) -> Unit = {},
    internal val realtime: () -> Long = monoClock,
    internal val isForeground: () -> Boolean = { true },
    private val readFile: (String) -> ByteArray = { java.io.File(it).readBytes() },
    private val discard: (List<String>) -> Unit = {},
) {
    // 下面几样是 internal：会话抽屉的那几个方法在同一个包的 EngineSessions.kt 里（Engine.kt 不超过 400 行）。
    internal val scope = CoroutineScope(SupervisorJob() + dispatcher)

    internal val _core = MutableStateFlow<CoreStatus>(CoreStatus.Starting)
    internal val _open = MutableStateFlow(OpenSession())
    internal val replies = Replies(scope, log, asked = { id -> transcript.step(id)?.asked }, cancelledAsk = { transcript.askCancelled(it) })
    internal val _sessions = MutableStateFlow<List<SessionInfo>>(emptyList())

    private val _live = MutableStateFlow<ChatItem?>(null)

    val core: StateFlow<CoreStatus> = _core.asStateFlow()
    val open: StateFlow<OpenSession> = _open.asStateFlow()

    /**
     * 正在长的那一块回答、或者在进行的那一段时间线（流式时）。只有它变了的时候（会话别的都没变、列表里别的行都是同一个实例），Engine 不再交一份新的
     * [open]，只换这里：页面上只有那一行读它、只有那一行重组重排，整个对话页和列表不跟着重组。[open] 里那一行的块可能是
     * 旧的，界面照 key 对上了就用这里的。
     */
    val live: StateFlow<ChatItem?> = _live.asStateFlow()
    val pending: StateFlow<List<Pending>> = replies.pending
    val sessions: StateFlow<List<SessionInfo>> = _sessions.asStateFlow()

    // 排队（docs/02 第七节第 4 条）：每个会话一份，页面只看当前会话的那一份（[queue]）。不进 [open]：流式时不跟着它重组。
    internal val queues = Queues()
    internal val _queue = MutableStateFlow(Queues.EMPTY)
    val queue: StateFlow<MessageQueue> = _queue.asStateFlow()

    /** 「立即发送」：已经发了取消，这一轮一结束就发排着的（不论这一轮怎么结束的）。 */
    internal var sendNowAfterCancel = false

    // 察觉在后台被系统冻住过（EngineFreeze.kt）：一轮在跑时的心跳；提示过的会话；当前的提示。
    internal val freezeWatch = FreezeWatch()
    internal var heartbeat: kotlinx.coroutines.Job? = null
    internal val freezeNoted = HashSet<String>()
    internal val _freeze = MutableStateFlow<FreezeNote?>(null)

    /** 这一轮在后台被系统暂停过（同一个会话只提示一次）；看过了调 [dismissFreeze]。 */
    val freeze: StateFlow<FreezeNote?> = _freeze.asStateFlow()

    /** 设置页的那一半（供应商、默认模型、一般设置、提示词）。写过设置，开着的会话就「过期」了（[stale]）。 */
    val settings = SettingsHub(scope, { client }, log).also { it.onWritten = { stale = true } }

    /**
     * 当前会话过期了：打开以后设置改过（供应商的地址、密钥、默认模型、提示词……）。核心里开着的会话一直用它打开时读到的配置，
     * 所以下一句话发出去以前先重接（[reattach]：session/close 再 session/resume，核心照日志重开、读新的配置）。
     * 新开、载入、重接成了的会话不过期。
     */
    internal var stale = false

    internal val transcript = Transcript(wallClock)
    private val throttle = Throttle(scope, THROTTLE_MS, monoClock) { publish() }
    internal var client: AcpClient? = null

    /** 首次引导在这个进程里提过没有（只提一次；Activity 重建不再提）。 */
    internal var onboardingOffered = false

    /** 每起一次核心加一；旧连接晚到的事（退出、事件）对不上就丢掉。 */
    private var generation = 0
    private var exit: Pair<Int, List<String>>? = null
    internal var disconnected = false

    /** 当前会话的状态（[publish] 时连同消息列表一起交出去）。 */
    internal var session = OpenSession()

    /** 列表里显示着的、界面发的图（换会话、清空列表时交给 [discard] 删掉）。 */
    private val shownPictures = ArrayList<String>()
    /** 最近一次核心报告的可用命令和是哪个会话的（[openNew] 拿到会话编号以前就到了的也不丢）。 */
    private var commandsSeen: Pair<String, List<AvailableCommand>>? = null

    /** 这一轮发出时用的模型（脚注写它）。 */
    private var turnModel: String? = null

    /** 起核心、握手、开一个新会话。 */
    fun start() {
        scope.launch { connect(resume = null) }
    }

    /** 核心退出以后重新起：照会话编号 session/load 接着用（历史由核心重放）。 */
    fun restart() {
        scope.launch { connect(resume = session.sessionId) }
    }

    /** 发一句、开始一轮（会话过期了先重接）。只在 [scope] 的线程上调；有一轮在跑时什么都不做。 */
    internal suspend fun startTurn(text: String, attachments: List<Attachment> = emptyList()) {
        val c = client ?: return
        val id = session.sessionId ?: return
        if (session.running) return
        val pictures = attachments.filterIsInstance<Attachment.Picture>().map { it.path }
        val files = attachments.filterIsInstance<Attachment.File>().map { SentFile(it.name, it.path, it.size) }
        shownPictures += pictures
        transcript.userMessage(text, live = true, pictures = pictures, files = files)
        session = session.copy(running = true)
        throttle.flushNow()
        startHeartbeat()
        if (stale) {
            val why = reattach(c, id)
            if (why != null) {
                // 重接不成（例如核心没有能用的模型了）：这一轮写出核心的话；会话还算过期，改好设置以后下一句再试。
                finishTurn(TurnOutcome.Failed(why, null))
                return
            }
        }
        turnModel = session.model?.currentValue
        try {
            val blocks = try {
                PromptBlocks.build(text, attachments, readFile)
            } catch (e: java.io.IOException) {
                // 附件的文件没了（缓存被系统清掉、文件被删）：这一轮不发，写出原因。
                finishTurn(TurnOutcome.Failed(e.message ?: e.toString(), ATTACHMENT_UNREADABLE))
                return
            }
            c.prompt(id, blocks)
        } catch (e: RpcException) {
            // 一轮出错：事件流里的 PromptFinished 带着这个错误，在那里收尾。
            log("prompt failed: ${e.code} ${e.message}")
        } catch (_: ConnectionClosedException) {
            // 连接断了：事件流里的 Disconnected 收尾。
        } catch (e: Exception) {
            // 回答的形状不对：没有 PromptFinished，在这里收尾。
            finishTurn(TurnOutcome.Failed(e.message ?: e.toString(), null))
        }
    }

    /** 停下这一轮：发 session/cancel；还开着的确认、提问照规范回「取消」。 */
    fun cancel() {
        scope.launch {
            val c = client ?: return@launch
            val id = session.sessionId ?: return@launch
            if (!session.running) return@launch
            replies.cancelAll()
            runCatching { c.cancel(id) }.onFailure { log("cancel failed: $it") }
        }
    }

    /** 换一个配置项（模型 `model`、思考程度 `effort`）。 */
    fun setOption(configId: String, value: String) {
        scope.launch {
            val c = client ?: return@launch
            val id = session.sessionId ?: return@launch
            optionCalls++
            try {
                val options = c.setConfigOption(id, configId, value)
                if (session.sessionId == id) session = session.copy(options = options)
            } catch (e: Exception) {
                session = session.copy(error = e.message ?: e.toString())
            } finally {
                optionCalls--
            }
            publish()
        }
    }

    /** 在途的 session/set_config_option 有几个（[refreshModelFacts] 看它，免得把人刚换的模型换回去）。 */
    internal var optionCalls = 0

    /** 回答确认：[optionId] 是核心给的选项；null 是拒绝（返回键）。 */
    fun answerPermission(id: Any, optionId: String?) = replies.answerPermission(id, optionId)

    /** 回答提问：[content] 是填好的表单（qN → 字或者字的列表）；null 是跳过。 */
    fun answerQuestion(id: Any, content: Map<String, Any>?) = replies.answerQuestion(id, content)

    fun dismissError() {
        scope.launch {
            session = session.copy(error = null)
            publish()
        }
    }

    /** 关掉核心（应用退出时）。 */
    fun close() {
        generation++
        client?.close()
        scope.cancel()
    }

    private suspend fun connect(resume: String?) {
        generation++
        val gen = generation
        client?.close()
        client = null
        exit = null
        disconnected = false
        replies.clear()
        _core.value = CoreStatus.Starting
        val transport = try {
            launcher.launch { code, tail -> scope.launch { if (gen == generation) onExit(code, tail) } }
        } catch (e: Exception) {
            _core.value = CoreStatus.Failed(e.message ?: e.toString())
            return
        }
        val c = AcpClient(transport, log)
        client = c
        scope.launch { c.events.collect { if (gen == generation) handle(it) } }
        val init = try {
            c.initialize(clientInfo)
        } catch (e: Exception) {
            if (!disconnected) _core.value = CoreStatus.Failed(e.message ?: e.toString())
            return
        }
        val settingsVersion = init.agentCapabilities.settingsVersion
        _core.value = CoreStatus.Ready(init.agentInfo?.name, init.agentInfo?.version, settingsVersion)
        settings.connected(settingsVersion)
        val cwd = session.cwd.ifEmpty { workDir() }
        if (resume != null) load(c, resume, cwd) else openFirst(c, cwd)
    }

    /** 清空消息列表；列表里显示着的图交给 [discard]。 */
    private fun clearTranscript() {
        transcript.clear()
        if (shownPictures.isNotEmpty()) {
            discard(ArrayList(shownPictures))
            shownPictures.clear()
        }
    }

    internal suspend fun openNew(c: AcpClient, cwd: String) {
        stale = false
        clearTranscript()
        session = OpenSession(status = SessionStatus.Opening, cwd = cwd)
        showQueue()
        publish()
        session = try {
            val s = c.newSession(cwd)
            // 核心回了新建以后才报命令；万一先到了（那时还不认这个会话编号），从 commandsSeen 补上
            session.copy(status = SessionStatus.Open, sessionId = s.sessionId, options = s.configOptions,
                commands = commandsSeen?.takeIf { it.first == s.sessionId }?.second.orEmpty())
        } catch (e: RpcException) {
            // 核心开不成会话时回 -32603：没有能用的模型（没配，或者配置读不了）；cwd 不对回 -32602。
            val status = if (e.code == RpcException.INTERNAL_ERROR) SessionStatus.NoModel(e.message.orEmpty())
            else SessionStatus.Failed(e.message.orEmpty())
            session.copy(status = status)
        } catch (e: Exception) {
            session.copy(status = SessionStatus.Failed(e.message ?: e.toString()))
        }
        publish()
    }

    internal suspend fun load(c: AcpClient, id: String, cwd: String) {
        stale = false
        clearTranscript()
        // 用量是上一个会话的，换会话时清掉（重放里核心会再报这个会话的）。
        session = session.copy(status = SessionStatus.Opening, sessionId = id, cwd = cwd, replaying = true,
            running = false, compacting = false, usage = null, sessionUsage = null, commands = emptyList())
        showQueue()
        publish()
        try {
            val s = c.loadSession(id, cwd)
            session = session.copy(status = SessionStatus.Open, options = s.configOptions)
        } catch (e: Exception) {
            log("load $id failed: $e")
            if (!disconnected) openNew(c, cwd)
            return
        }
        publish()
        refreshTitle(c)
    }

    private fun handle(event: AcpEvent) {
        when (event) {
            is AcpEvent.Update -> {
                (event.update as? SessionUpdate.AvailableCommandsUpdate)?.let { commandsSeen = event.sessionId to it.commands }
                if (event.sessionId == session.sessionId) {
                    val changed = Updates.apply(event.update, transcript, wallClock)
                    if (changed != null) session = changed(session)
                    // 载入时历史在重放：放完（ReplayFinished）一次交出去，不一段一段排版。
                    if (!session.replaying) throttle.poke()
                }
            }
            is AcpEvent.PromptFinished -> if (event.sessionId == session.sessionId) {
                val e = event.error
                finishTurn(
                    when {
                        e != null -> TurnOutcome.Failed(e.message.orEmpty(), e.dataString("class"))
                        event.stopReason == StopReason.CANCELLED -> TurnOutcome.Cancelled
                        event.stopReason == StopReason.MAX_TURN_REQUESTS -> TurnOutcome.StepLimit
                        else -> TurnOutcome.Done
                    },
                )
            }
            is AcpEvent.ReplayFinished -> if (event.sessionId == session.sessionId) {
                session = session.copy(replaying = false)
                throttle.flushNow()
            }
            is AcpEvent.Disconnected -> onDisconnected()
            is AcpEvent.RequestWithdrawn -> replies.withdrawn(event.requestId)
            is AcpEvent.UnknownNotification -> log("unknown notification ${event.method}")
            else -> replies.arrived(event)
        }
    }

    private fun finishTurn(outcome: TurnOutcome) {
        if (!session.running) return
        transcript.finishTurn(outcome, turnModel)
        session = session.copy(running = false)
        stopHeartbeat()
        throttle.flushNow()
        client?.let { c -> scope.launch { refreshTitle(c) } }
        afterTurn(outcome)
    }

    private fun onDisconnected() {
        disconnected = true
        settings.disconnected()
        replies.clear()
        if (session.running) {
            transcript.abandonRunning()
            transcript.finishTurn(TurnOutcome.CoreExited, turnModel)
        }
        session = session.copy(running = false, replaying = false, compacting = false)
        sendNowAfterCancel = false
        stopHeartbeat()
        session.sessionId?.let { queues.hold(it, Hold.CORE_EXITED) }
        showQueue()
        val e = exit
        _core.value = CoreStatus.Exited(e?.first, e?.second.orEmpty())
        throttle.flushNow()
    }

    private fun onExit(code: Int, tail: List<String>) {
        exit = code to tail
        if (_core.value is CoreStatus.Exited || disconnected) _core.value = CoreStatus.Exited(code, tail)
    }

    internal fun publish() {
        val items = transcript.snapshot()
        val prev = _open.value
        val tail = items.lastOrNull()
        if (tail != null && LiveTail.onlyTailChanged(prev, session, items)) {
            _live.value = tail
            return
        }
        _open.value = session.copy(items = items)
        _live.value = null
    }

    companion object {
        const val THROTTLE_MS = 50L

        /** 附件的文件读不了时，这一轮的出错分类（核心的分类是 `data.class`，这一个是应用自己的）。 */
        const val ATTACHMENT_UNREADABLE = "attachment_unreadable"
    }
}
