package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.acp.AvailableCommand
import io.github.miyu_agent.litemiyu.acp.ConfigOption
import io.github.miyu_agent.litemiyu.acp.AcpClient
import io.github.miyu_agent.litemiyu.acp.AcpEvent
import io.github.miyu_agent.litemiyu.acp.Implementation
import io.github.miyu_agent.litemiyu.acp.SessionInfo
import io.github.miyu_agent.litemiyu.acp.SessionUpdate
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * 应用和核心之间唯一的一层（docs/02 第二节）：起核心、握手、开会话、发话、取消、换模型，把核心发来的事收成页面要的状态。
 * 进程里只有一个，由 Application 持有，不随页面重建。
 *
 * **几个会话同时运行**（docs/02 第十节）：每个打开过的会话各有一份状态（[Chat]，按会话编号存在 [chats]），核心来的每条通知照
 * `sessionId` 并进那一份；「正在看的会话」（[view]）只是指向其中一份。切会话只是换指向：切走的接着跑，切回来就是它现在的样子。
 * 页面上的 [open]、[live]、[queue]、[pending]、[freeze] 只是正在看的那一份；会话列表上的标记是 [activity]。
 *
 * 线程：所有状态只在 [dispatcher]（一条线程）上改；页面在主线程上调这里的方法，方法把活交给那条线程，马上返回。
 *
 * 流式：核心一段一段发字，并进那个会话的 [Transcript]；正在看的会话最多每 [THROTTLE_MS] 毫秒向 [open] 交一次新的状态（[Throttle]）。
 * 不在看的会话来的字只改它自己的那一份，不交给页面（页面不重组、不重画）。
 *
 * @param workDir 新会话的工作目录（[WorkDirs]）。
 * @param resolveDir 人填的工作目录换成真实路径（[WorkDirs.resolve]）。
 * @param wallClock 墙上时间（毫秒），脚注的时刻、每一步的用时。
 * @param monoClock 单调时钟（毫秒），节流用。
 * @param realtime 开机以来的时钟（毫秒，冻住、深睡都照走；Android 上是 `SystemClock.elapsedRealtime`），察觉被冻住（[FreezeWatch]）用。
 * @param isForeground 应用在不在前台（别的线程上读）。
 * @param discard 不再显示的图片文件（发出去的话里的图；一个会话的状态收掉、删会话时）交给它删掉。
 */
class Engine(
    private val launcher: CoreLauncher,
    internal val workDir: () -> String,
    internal val resolveDir: (String) -> String = { it },
    private val clientInfo: Implementation,
    internal val dispatcher: CoroutineDispatcher = Dispatchers.Default.limitedParallelism(1),
    internal val wallClock: () -> Long = System::currentTimeMillis,
    internal val monoClock: () -> Long = { System.nanoTime() / 1_000_000 },
    internal val log: (String) -> Unit = {},
    internal val realtime: () -> Long = monoClock,
    internal val isForeground: () -> Boolean = { true },
    internal val discard: (List<String>) -> Unit = {},
) {
    // 下面几样是 internal：会话、排队、标记的那几个方法在同一个包的 Engine*.kt 里（Engine.kt 不超过 400 行）。
    internal val scope = CoroutineScope(SupervisorJob() + dispatcher)

    internal val _core = MutableStateFlow<CoreStatus>(CoreStatus.Starting)
    internal val _open = MutableStateFlow(OpenSession())
    internal val replies = Replies(
        scope,
        log,
        asked = { sid, id -> chatOf(sid)?.transcript?.step(id)?.asked },
        cancelledAsk = { sid, id -> chatOf(sid)?.transcript?.askCancelled(id) },
        owner = ::askOwner,
        changed = ::pendingChanged,
    )
    internal val _sessions = MutableStateFlow<List<SessionInfo>>(emptyList())
    // 正在删的一批（EngineRemove.kt）：抽屉照它先不画、写进度；删完交一次结果
    internal val _removal = MutableStateFlow<Removal?>(null)
    internal val removalDone = MutableSharedFlow<Removal>(extraBufferCapacity = 8)

    internal val _live = MutableStateFlow<ChatItem?>(null)

    val core: StateFlow<CoreStatus> = _core.asStateFlow()

    /** 正在看的会话。 */
    val open: StateFlow<OpenSession> = _open.asStateFlow()

    /**
     * 正在看的会话里正在长的那一块回答、或者在进行的那一段时间线（流式时）。只有它变了的时候（会话别的都没变、列表里别的行都是同一个实例），Engine 不再交一份新的
     * [open]，只换这里：页面上只有那一行读它、只有那一行重组重排，整个对话页和列表不跟着重组。[open] 里那一行的块可能是
     * 旧的，界面照 key 对上了就用这里的。
     */
    val live: StateFlow<ChatItem?> = _live.asStateFlow()

    /** 正在看的会话在等人回答的确认和提问。 */
    internal val _pending = MutableStateFlow<List<Pending>>(emptyList())
    val pending: StateFlow<List<Pending>> = _pending.asStateFlow()

    /** 所有会话在等人回答的（系统通知看它）。 */
    val allPending: StateFlow<List<Pending>> = replies.pending
    val sessions: StateFlow<List<SessionInfo>> = _sessions.asStateFlow()

    // 排队（docs/02 第七节第 4 条）：每个会话一份，页面只看正在看的那一份（[queue]）。不进 [open]：流式时不跟着它重组。
    internal val queues = Queues()
    internal val _queue = MutableStateFlow(Queues.EMPTY)
    val queue: StateFlow<MessageQueue> = _queue.asStateFlow()

    // 会话列表上的标记（EngineMarks.kt）：在跑、在等你、做完了没看；不在看的会话有事时的横幅；一轮结束（系统通知）；有新内容（唤醒锁）。
    internal val _activity = MutableStateFlow<Map<String, SessionActivity>>(emptyMap())
    val activity: StateFlow<Map<String, SessionActivity>> = _activity.asStateFlow()
    internal val unseen = HashMap<String, Unseen>()
    internal val _otherNote = MutableStateFlow<OtherNote?>(null)
    val otherNote: StateFlow<OtherNote?> = _otherNote.asStateFlow()
    internal val _ended = MutableSharedFlow<TurnEnd>(extraBufferCapacity = 64)
    val ended: SharedFlow<TurnEnd> = _ended.asSharedFlow()
    internal val _beat = MutableStateFlow(0L)

    // 后台命令和子代理（EngineJobs.kt）：正在看的会话的列表；停一个、全部停下的结果。核心带这一样（`_meta.litemiyu.jobs`）时才取。
    internal val _jobs = MutableStateFlow(io.github.miyu_agent.litemiyu.acp.JobList.EMPTY)
    val jobs: StateFlow<io.github.miyu_agent.litemiyu.acp.JobList> = _jobs.asStateFlow()
    internal val _jobNotes = MutableSharedFlow<JobNote>(extraBufferCapacity = 8)
    val jobNotes: SharedFlow<JobNote> = _jobNotes.asSharedFlow(); internal var jobsOn = false
    // 切进去看的子代理（EngineAgents.kt）：在看的那一个、到后台时在看的（回前台再看）；核心带不带 agents、peers 两样
    internal var peek: Peek? = null; internal var pausedPeek: Pair<String, String>? = null
    internal var agentsOn = false; internal var peersOn = false; internal var loopVersion = 0

    /** 核心重放时给回报打标记（`_meta.litemiyu.replayMarks`）；旧的核心没有，回报的原文另认（[Updates.apply]）。 */
    private var replayMarks = false

    // 撤回（EngineUndo.kt）：放回输入框的话、要说一句的（撤不成、重新生成时图没带上）。
    internal val _takenBack = MutableSharedFlow<TakenBack>(extraBufferCapacity = 8)
    val takenBack: SharedFlow<TakenBack> = _takenBack.asSharedFlow()
    internal val _undoNotes = MutableSharedFlow<UndoNote>(extraBufferCapacity = 8)
    val undoNotes: SharedFlow<UndoNote> = _undoNotes.asSharedFlow()
    internal val _restored = MutableSharedFlow<Restored>(extraBufferCapacity = 8)
    val restored: SharedFlow<Restored> = _restored.asSharedFlow()

    // 改名的结果（EngineRename.kt）：界面弹一句
    internal val renameNotesFlow = MutableSharedFlow<RenameNote>(extraBufferCapacity = 8)
    val renameNotes: SharedFlow<RenameNote> = renameNotesFlow.asSharedFlow()

    /** 有新内容的时刻（任何一个会话；最多一秒换一次）：一轮在跑时唤醒锁看它。 */
    val beat: StateFlow<Long> = _beat.asStateFlow()

    // 察觉在后台被系统冻住过（EngineFreeze.kt）：有一轮在跑时的心跳；提示过的会话；各会话的提示；正在看的那一条。
    internal val freezeWatch = FreezeWatch()
    internal var heartbeat: kotlinx.coroutines.Job? = null
    internal val freezeNoted = HashSet<String>()
    internal val freezeNotes = HashMap<String, FreezeNote>()
    internal val _freeze = MutableStateFlow<FreezeNote?>(null)

    /** 正在看的会话的这一轮在后台被系统暂停过（同一个会话只提示一次）；看过了调 [dismissFreeze]。 */
    val freeze: StateFlow<FreezeNote?> = _freeze.asStateFlow()

    /** 设置页的那一半（供应商、默认模型、一般设置、提示词）。写过设置，开着的会话就都「过期」了（[Chat.stale]）。 */
    val settings = SettingsHub(scope, { client }, log).also { it.onWritten = { chats.values.forEach { c -> c.stale = true }; view.stale = true } }

    internal val throttle = Throttle(scope, THROTTLE_MS, monoClock) { publish() }
    internal var client: AcpClient? = null

    /** 打开过、还留在内存里的会话（键是会话编号）。 */
    internal val chats = LinkedHashMap<String, Chat>()

    /** 正在看的那一份（新会话拿到编号以前不在 [chats] 里）。 */
    internal var view = Chat(wallClock)
    internal var uses = 0L

    /** 各会话输入框里没发的字、附件区（页面在切会话时存取，主线程上用）。 */
    val drafts = SessionDrafts()

    /** 首次引导在这个进程里提过没有（只提一次；Activity 重建不再提）。 */
    internal var onboardingOffered = false

    /** 每起一次核心加一；旧连接晚到的事（退出、事件）对不上就丢掉。 */
    private var generation = 0
    private var exit: Pair<Int, List<String>>? = null
    internal var disconnected = false

    /** 正在看的会话的状态（[publish] 时连同消息列表一起交出去）。 */
    internal val session: OpenSession get() = view.session

    /** 最近一次核心报告的可用命令和是哪个会话的（[openNew] 拿到会话编号以前就到了的也不丢）。 */
    internal var commandsSeen: Pair<String, List<AvailableCommand>>? = null

    /**
     * 起核心、握手，回到上次正在看的会话 [last]（应用自己记着的编号；它已经不在了才开新的，[openFirst]）。
     */
    fun start(last: String? = null) {
        scope.launch { connect(resume = null, last = last) }
    }

    /** 核心退出以后重新起：照正在看的会话的编号 session/load 接着用（历史由核心重放）；别的会话用到时再载入。 */
    fun restart() {
        scope.launch { connect(resume = view.id) }
    }

    /** 会话 [sid] 在内存里的那一份。 */
    internal fun chatOf(sid: String?): Chat? = sid?.let { chats[it] } ?: view.takeIf { sid != null && it.id == sid }

    /** 停下正在看的会话的这一轮：发 session/cancel；它还开着的确认、提问照规范回「取消」。 */
    fun cancel() {
        scope.launch { view.id?.let { cancelTurn(it) } }
    }

    /** 停下会话 [sessionId] 的这一轮（「正在工作」的通知上的「停止」）。别的会话不动。 */
    fun cancel(sessionId: String) {
        scope.launch { cancelTurn(sessionId) }
    }

    internal suspend fun cancelTurn(sessionId: String) {
        val c = client ?: return
        val chat = chatOf(sessionId) ?: return
        if (!chat.session.running) return
        // 还没有任何输出、没有排着的话、是你说的话开的一轮：结束以后撤掉它，话放回输入框（终端、miyu-web 同一条）
        chat.takeBack = !chat.turnOutput && chat.wokeTurn == null && queues.of(sessionId).isEmpty
        replies.cancelSession(sessionId)
        runCatching { c.cancel(sessionId) }.onFailure { log("cancel failed: $it") }
    }

    /** 换正在看的会话的一个配置项（模型 `model`、思考程度 `effort`）。换模型成了，它也成为以后新会话的默认（[SettingsHub.chatDefaultQuietly]）。 */
    fun setOption(configId: String, value: String) {
        scope.launch {
            val c = client ?: return@launch
            val chat = view
            val id = chat.id ?: return@launch
            optionCalls++
            try {
                val options = c.setConfigOption(id, configId, value)
                chat.session = chat.session.copy(options = options)
                // 换的模型同时成为以后新会话的默认（同终端 /model）
                if (configId == ConfigOption.MODEL) settings.chatDefaultQuietly(value)
            } catch (e: Exception) {
                chat.session = chat.session.copy(error = e.message ?: e.toString())
            } finally {
                optionCalls--
            }
            if (chat === view) publish()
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
            view.session = view.session.copy(error = null)
            publish()
        }
    }

    /** 关掉核心（应用退出时）。 */
    fun close() {
        generation++
        client?.close()
        scope.cancel()
    }

    private suspend fun connect(resume: String?, last: String? = null) {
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
        val caps = init.agentCapabilities
        jobsOn = caps.jobsVersion != null
        agentsOn = caps.agentsVersion != null
        peersOn = caps.peersVersion != null
        loopVersion = caps.loopVersion ?: 0
        replayMarks = caps.replayMarksVersion != null
        _core.value = CoreStatus.Ready(init.agentInfo?.name, init.agentInfo?.version, settingsVersion, caps.undoVersion != null, caps.renameVersion != null, caps.restoreVersion != null, jobsOn, caps.linuxVersion != null, caps.skillsVersion != null)
        settings.connected(settingsVersion, caps.modelsVersion)
        val cwd = view.session.cwd.ifEmpty { workDir() }
        if (resume != null) load(c, chatFor(resume), resume, cwd) else openFirst(c, cwd, last)
    }

    private fun handle(event: AcpEvent) {
        when (event) {
            is AcpEvent.Update -> {
                (event.update as? SessionUpdate.AvailableCommandsUpdate)?.let { commandsSeen = event.sessionId to it.commands }
                val chat = target(event.sessionId) ?: return
                if (chat.session.running && Updates.isOutput(event.update)) chat.turnOutput = true
                val changed = Updates.apply(event.update, chat.transcript, replayMarks, { _jobNotes.tryEmit(JobNote.Said(it)) }, wallClock)
                if (changed != null) {
                    val before = chat.session.title
                    chat.session = changed(chat.session)
                    if (chat.session.title != before) markChanged()
                }
                // 载入时历史在重放：放完（ReplayFinished）一次交出去，不一段一段排版。不在看的会话不交（页面不重组）。
                if (chat === shown() && !chat.session.replaying) throttle.poke()
                beatNow()
            }
            is AcpEvent.PromptFinished -> chatOf(event.sessionId)?.let { promptFinished(it, event) }
            is AcpEvent.Woke -> woke(event)
            is AcpEvent.Retry -> target(event.sessionId)?.let { retried(it, event.note) }
            is AcpEvent.Jobs -> jobsArrived(event)
            is AcpEvent.Loop -> loopChanged(event)
            is AcpEvent.Notice -> coreNotice(event)
            is AcpEvent.ReplayFinished -> chatOf(event.sessionId)?.let { chat ->
                chat.session = chat.session.copy(replaying = false)
                if (chat === view) throttle.flushNow()
            }
            is AcpEvent.CaughtUp -> event.done.complete(Unit)
            is AcpEvent.Disconnected -> onDisconnected()
            is AcpEvent.RequestWithdrawn -> replies.withdrawn(event.requestId)
            is AcpEvent.UnknownNotification -> log("unknown notification ${event.method}")
            else -> replies.arrived(event)
        }
    }

    /** 一轮结束了：脚注、标记、排着的话。[draw] 为假时不画脚注（要撤掉的那一轮，[promptFinished]）。 */
    internal fun finishTurn(chat: Chat, outcome: TurnOutcome, draw: Boolean = true) {
        if (!chat.session.running) return
        if (draw) chat.transcript.finishTurn(outcome, chat.turnModel)
        chat.wokeTurn = null
        chat.session = chat.session.copy(running = false, retry = null, compacting = null)
        if (none { it.session.running }) stopHeartbeat()
        if (chat === view) throttle.flushNow()
        turnEnded(chat, outcome)
        client?.let { c -> scope.launch { refreshTitle(c) } }
        afterTurn(chat, outcome)
    }

    private fun onDisconnected() {
        disconnected = true
        peek = null
        settings.disconnected()
        replies.clear()
        for (chat in all()) {
            if (chat.session.running) {
                chat.transcript.abandonRunning()
                chat.transcript.finishTurn(TurnOutcome.CoreExited, chat.turnModel)
            }
            chat.session = chat.session.copy(running = false, replaying = false, compacting = null, retry = null, reverting = false, loop = null, notices = emptyList())
            chat.wokeTurn = null
            jobsGone(chat)
            chat.id?.let { queues.hold(it, Hold.CORE_EXITED) }
            // 新起的核心里这些会话都还没打开：用到时照编号载入。
            chat.reload = true
        }
        stopHeartbeat()
        showQueue()
        markChanged()
        val e = exit
        _core.value = CoreStatus.Exited(e?.first, e?.second.orEmpty())
        throttle.flushNow()
    }

    private fun onExit(code: Int, tail: List<String>) {
        exit = code to tail
        if (_core.value is CoreStatus.Exited || disconnected) _core.value = CoreStatus.Exited(code, tail)
    }

    /** 内存里的每一份（正在看的那一份还没拿到编号时也算）。 */
    internal fun all(): List<Chat> = if (view.id == null || chats[view.id] !== view) chats.values + view else chats.values.toList()

    internal inline fun none(pred: (Chat) -> Boolean): Boolean = all().none(pred)

    /** 把正在看的会话交给页面。 */
    internal fun publish() {
        val chat = shown()
        val items = chat.transcript.snapshot()
        val prev = _open.value
        val tail = items.lastOrNull()
        if (tail != null && prev.sessionId == chat.id && LiveTail.onlyTailChanged(prev, chat.session, items)) {
            _live.value = tail
            return
        }
        _open.value = chat.session.copy(items = items)
        _live.value = null
    }

    companion object {
        const val THROTTLE_MS = 50L

        /** 附件的文件读不了时，这一轮的出错分类（核心的分类是 `data.class`，这一个是应用自己的）。 */
        const val ATTACHMENT_UNREADABLE = "attachment_unreadable"

        /** 内存里最多留几个会话的状态：同核心同时醒着的个数（`lm2/src/cli/acp/mod.rs` 的 AWAKE）。在跑的、在等人的、正在看的不算在收的里面。 */
        const val KEEP = 8
    }
}
