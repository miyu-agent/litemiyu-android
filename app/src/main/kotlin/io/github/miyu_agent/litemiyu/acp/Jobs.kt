package io.github.miyu_agent.litemiyu.acp

import org.json.JSONObject

// 后台命令和子代理（docs/01 第十一节，核心 AD-46、AD-47 起，能力号 `_meta.litemiyu.jobs`）：列表、变化的通知、输出、停一个、全部停下。
// 会话要先开在这条连接上（session/new、load、resume 过）。任务编号（`j1`、`j2`……）由核心起，当成不透明的字。

/** 后台命令还是子代理。 */
enum class JobKind { COMMAND, AGENT }

/** 任务编号（`j2`、`j2.1`）照一段一段的数比（miyu-web `compareJobs`、核心列表的次序）；不是 `j数.数` 写法的照字比。 */
object JobIds {
    fun compare(a: String, b: String): Int {
        val pa = parts(a)
        val pb = parts(b)
        if (pa == null || pb == null) return a.compareTo(b)
        for (i in 0 until maxOf(pa.size, pb.size)) {
            if (i >= pa.size) return -1
            if (i >= pb.size) return 1
            if (pa[i] != pb[i]) return pa[i].compareTo(pb[i])
        }
        return 0
    }

    private fun parts(id: String): List<Long>? =
        if (id.length < 2 || id[0] != 'j') null else id.substring(1).split('.').map { it.toLongOrNull() ?: return null }
}

/** 列表里一项的状态（`state`）。认不得的当 [STOPPED]（结束了、不是出错）。 */
enum class JobState {
    RUNNING, DONE, FAILED, STOPPED;

    companion object {
        fun of(wire: String?): JobState = when (wire) {
            "running" -> RUNNING
            "done" -> DONE
            "failed" -> FAILED
            else -> STOPPED
        }
    }
}

/**
 * 列表里的一项。[label] 是终端面板这一行后面写的状态（「（运行中 2s）」「（失败 · 退出码 1）」……，核心照界面语言写好）；在跑的那一句
 * 里的用时是取列表那一刻的，界面要走表照 [startedAt] 自己算。子代理另有 [session]、[fork]，在跑的有 [working]、[tools]。
 */
data class Job(
    val job: String,
    val kind: JobKind,
    val title: String,
    val command: String?,
    val state: JobState,
    val reason: String?,
    val exitCode: Int?,
    val signal: Int?,
    val startedAt: Long?,
    val endedAt: Long?,
    val tookMs: Long?,
    val label: String,
    val session: String? = null,
    val fork: Boolean = false,
    val working: Boolean = false,
    val tools: List<String> = emptyList(),
    /**
     * 子代理（核心 AD-51 起，`agents = 1`）：终端状态行上「正在做什么」那一列的字（「思考中」「执行命令 · 对象」「完成」……，核心照终端写好；
     * 一轮没在跑的是空字，旧的核心没有这一格是 null），[tokens] 是它一共用了多少 token（0 的终端不写）。
     */
    val status: String? = null,
    val tokens: Long = 0,
    /**
     * 派它的那个子代理的任务编号（核心 `jobs = 2` 起，docs/01 文末「核心变基到主线 613fb25 以后的变化」第 4 条）：子代理再派的（孙辈）也在这个会话的
     * 列表里，挂在它的上一级下面；这个会话自己派的、旧的核心（`jobs = 1`，没有这一格）是 null。
     */
    val parent: String? = null,
    /**
     * 子代理能不能说话（核心 `agents = 2` 起，docs/01 第三十节）：这一次核心运行里派的、没停、叫得起来的是 true；停了的、叫不起来的、以前的
     * 运行里派的是 false；旧的核心没有这一格是 null（照只读）。
     */
    val talkable: Boolean? = null,
    /**
     * 在跑的子代理这一刻在等模型回答（核心 db049de 起 `activity.askingMs`，docs/01 第三十七节）：从发出这一次请求起的墙上时刻（毫秒，照收到的那一刻
     * 往回算：核心写列表时等了多少减掉）；在跑工具、两次请求之间、旧的核心是 null。
     */
    val askingSince: Long? = null,
    /** 父会话（AI）给它的留言还有几条没被它哪一次请求带上（`activity.unread`）；拿不到它的现场的、旧的核心是 null。 */
    val unread: Int? = null,
) {
    val running: Boolean get() = state == JobState.RUNNING

    /** 停下的原因是不是终端面板画黄色的那几种（超时、输出太大、太频繁）。 */
    val warned: Boolean get() = state == JobState.STOPPED && reason in WARNED

    companion object {
        private val WARNED = setOf("timed_out", "too_large", "too_chatty")

        fun parse(o: JSONObject, now: Long = System.currentTimeMillis()): Job? {
            val id = o.str("job") ?: return null
            val activity = o.obj("activity")
            return Job(
                job = id,
                kind = if (o.str("kind") == "agent") JobKind.AGENT else JobKind.COMMAND,
                title = o.str("title").orEmpty(),
                command = o.str("command"),
                state = JobState.of(o.str("state")),
                reason = o.str("reason"),
                exitCode = o.int("exitCode"),
                signal = o.int("signal"),
                startedAt = o.long("startedAt"),
                endedAt = o.long("endedAt"),
                tookMs = o.long("tookMs"),
                label = o.str("label").orEmpty(),
                session = o.str("session"),
                fork = o.bool("fork") == true,
                working = activity?.bool("working") == true,
                tools = activity?.arr("tools")?.strings().orEmpty(),
                status = o.str("status"),
                tokens = activity?.long("tokens") ?: 0,
                parent = o.str("parent"),
                talkable = o.bool("talkable"),
                askingSince = activity?.long("askingMs")?.let { now - it },
                unread = activity?.int("unread"),
            )
        }
    }
}

/**
 * 一个会话的整份列表（列表方法的回答、通知里的都是这个样子）。[commands]、[agents] 是在跑的后台命令、子代理各几个；[jobs] 照编号的先后，
 * 在跑的全部列，结束的最多列最近 50 个，再早的个数是 [omitted]。
 */
data class JobList(val commands: Int, val agents: Int, val jobs: List<Job>, val omitted: Int) {
    /** 在跑的一共几个（会话列表上的标记、「在不在忙」看它）：核心照旧只数这个会话自己派的。 */
    val running: Int get() = commands + agents

    /** 连孙辈一起在跑的几个（右侧边栏「N 个运行中」、开关上的转圈；核心 `jobs = 2` 起孙辈也在 [jobs] 里，旧的核心和 [running] 一样）。 */
    val runningAll: Int get() = jobs.count { it.running }

    companion object {
        val EMPTY = JobList(0, 0, emptyList(), 0)

        fun parse(o: JSONObject): JobList {
            val r = o.obj("running")
            return JobList(
                commands = r?.int("commands") ?: 0,
                agents = r?.int("agents") ?: 0,
                jobs = o.arr("jobs")?.objects().orEmpty().mapNotNull(Job::parse),
                omitted = o.int("omitted") ?: 0,
            )
        }
    }
}

/**
 * `_litemiyu/session/jobs/output` 的回答。后台命令：[text] 是输出的最后一截，[size] 是一共写了多少字节，[truncated] 是前面还有没给的，
 * [cleared] 是输出被清理了，[note] 是终端这种时候写的那一句（「没有输出」「输出已清理：……」）。子代理：[text] 是它最近说的一段话，
 * [thisTurn] 是不是这一轮说的，[tools] 是它这一步正在调的工具。
 */
data class JobOutput(
    val job: String,
    val kind: JobKind,
    val running: Boolean,
    val text: String,
    val size: Long?,
    val truncated: Boolean,
    val cleared: Boolean,
    val note: String?,
    val thisTurn: Boolean,
    val tools: List<String>,
) {
    companion object {
        fun parse(o: JSONObject): JobOutput = JobOutput(
            job = o.str("job").orEmpty(),
            kind = if (o.str("kind") == "agent") JobKind.AGENT else JobKind.COMMAND,
            running = o.bool("running") == true,
            text = o.str("text").orEmpty(),
            size = o.long("size"),
            truncated = o.bool("truncated") == true,
            cleared = o.bool("cleared") == true,
            note = o.str("note"),
            thisTurn = o.bool("thisTurn") == true,
            tools = o.arr("tools")?.strings().orEmpty(),
        )
    }
}

/** `_litemiyu/session/stop_all` 的回答：停了一轮没有、停了几条后台命令、几个子代理，停掉了循环、定时触发没有（docs/01 第二十节第四小节）。 */
data class StopAllResult(val turn: Boolean, val commands: Int, val agents: Int, val loop: Boolean = false)

/** 列表变了的通知（`_litemiyu/session/jobs`）：整份列表，[changed] 是这一次变的那一项。 */
data class JobsNote(val changed: String?, val list: JobList)

object JobsApi {
    const val NOTE = "_litemiyu/session/jobs"
    const val LIST = "_litemiyu/session/jobs/list"
    const val OUTPUT = "_litemiyu/session/jobs/output"
    const val STOP = "_litemiyu/session/jobs/stop"
    const val STOP_ALL = "_litemiyu/session/stop_all"

    /** 输出一次取多少字节（核心默认 16384，最大 65536）。终端面板读的是末尾 64 KiB；手机上一屏放不下那么多，取默认的。 */
    const val OUTPUT_BYTES = 16384
}

suspend fun AcpClient.listJobs(sessionId: String): JobList =
    decode(JobsApi.LIST) { JobList.parse(resultObject(JobsApi.LIST, call(JobsApi.LIST, JSONObject().put("sessionId", sessionId)))) }

suspend fun AcpClient.jobOutput(sessionId: String, job: String, maxBytes: Int = JobsApi.OUTPUT_BYTES): JobOutput {
    val params = JSONObject().put("sessionId", sessionId).put("job", job).put("maxBytes", maxBytes)
    return decode(JobsApi.OUTPUT) { JobOutput.parse(resultObject(JobsApi.OUTPUT, call(JobsApi.OUTPUT, params))) }
}

/** 停一个（核心停完、回报写进会话才回，最多等 10 秒）。已经结束了的抛 [RpcException]（[jobEnded]）。 */
suspend fun AcpClient.stopJob(sessionId: String, job: String) {
    call(JobsApi.STOP, JSONObject().put("sessionId", sessionId).put("job", job))
}

/** 全部停下：这一轮、后台命令、子代理（都停完了才回）。 */
suspend fun AcpClient.stopAll(sessionId: String): StopAllResult {
    val o = decode(JobsApi.STOP_ALL) { resultObject(JobsApi.STOP_ALL, call(JobsApi.STOP_ALL, JSONObject().put("sessionId", sessionId))) }
    return StopAllResult(o.bool("turn") == true, o.int("commands") ?: 0, o.int("agents") ?: 0, o.bool("loop") == true)
}

/** 停一个时它已经结束了（`-32600`，`data.reason` 是 `job_ended`），或者没有这个编号（`unknown_job`）。 */
val RpcException.jobEnded: Boolean
    get() = dataString("reason") == "job_ended" || dataString("reason") == "unknown_job"

// 切进去看子代理的对话（docs/01 第十五节第二条，核心 AD-52 起，能力号 `_meta.litemiyu.agents`）：先照 session/load 重放的样子把到现在为止的
// 对话发完（`sessionId` 是子会话自己的编号），再回答；之后照现场的样子推，直到 unview。

/** `_litemiyu/session/agents/view` 的回答：子会话的编号、是不是 fork 出来的、这一轮在不在跑、终端输入框右上角那一句（「子代理 · 名字」）。 */
data class AgentView(val job: String, val session: String, val fork: Boolean, val running: Boolean, val tag: String) {
    companion object {
        fun parse(o: JSONObject): AgentView = AgentView(
            job = o.str("job").orEmpty(),
            session = o.str("session").orEmpty(),
            fork = o.bool("fork") == true,
            running = o.bool("running") == true,
            tag = o.str("tag").orEmpty(),
        )
    }
}

object AgentsApi {
    const val VIEW = "_litemiyu/session/agents/view"
    const val UNVIEW = "_litemiyu/session/agents/unview"
}

suspend fun AcpClient.viewAgent(sessionId: String, job: String): AgentView {
    val params = JSONObject().put("sessionId", sessionId).put("job", job)
    return decode(AgentsApi.VIEW) { AgentView.parse(resultObject(AgentsApi.VIEW, call(AgentsApi.VIEW, params))) }
}

suspend fun AcpClient.unviewAgent(sessionId: String, job: String) {
    call(AgentsApi.UNVIEW, JSONObject().put("sessionId", sessionId).put("job", job))
}
