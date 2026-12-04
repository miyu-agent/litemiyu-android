package io.github.miyu_agent.litemiyu.linux

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.Executor

/** 一件装的事走到哪了。 */
enum class TaskPhase {
    /** 排在别的后面（一次只装一个：几个一起下、一起解只会都慢，空间也算不准）。 */
    WAITING,
    DOWNLOAD,
    UNPACK,
    FINISH,

    /** 在环境里装 Python 和 git。 */
    TOOLS,

    /** 发行版装好了（[LinuxTask.failure] 不是 null 时是 Python、git 没装上）。 */
    DONE,

    /** 发行版没装成（[LinuxTask.failure] 写原因）。 */
    FAILED,
}

/** 没成的原因：装发行版那一步的 [install]，或者装 Python、git 那一步的 [tools]；[detail] 是一句英文细节（「详细信息」里给）。 */
data class TaskFailure(val install: FailureKind? = null, val tools: ToolsFailure? = null, val detail: String = "")

/**
 * 一件装的事：装发行版 [id]（[withTools]：装好以后顺手装 Python 和 git），或者只给已经装好的装 Python 和 git（[toolsOnly]）。
 * [done]/[total]：下载的字节、解包的字节（分母是表里「解开大约多大」，只是大概）。[tools]：装 Python、git 走到哪。
 * [since]：这一段开始的时刻（单调钟，毫秒；界面写「已用 N 秒」）。
 */
data class LinuxTask(
    val id: String,
    val withTools: Boolean,
    val toolsOnly: Boolean = false,
    val phase: TaskPhase = TaskPhase.WAITING,
    val done: Long = 0,
    val total: Long = 0,
    val tools: ToolsScript.Step? = null,
    val failure: TaskFailure? = null,
    val since: Long = 0,
) {
    val active: Boolean get() = phase != TaskPhase.DONE && phase != TaskPhase.FAILED

    /** 这一段的进度（0～1）；不知道的是 null。 */
    val fraction: Float?
        get() = when (phase) {
            TaskPhase.DOWNLOAD, TaskPhase.UNPACK -> if (total > 0) (done.toFloat() / total).coerceIn(0f, 1f) else null
            TaskPhase.TOOLS -> tools?.fraction
            TaskPhase.FINISH -> 1f
            else -> null
        }
}

/**
 * 装发行版和装 Python、git 真正要做的事（设备上是 [LinuxHub] 接 [LinuxInstaller]、PRoot；单元测试换成假的）。都在后台线程上调。
 */
interface LinuxBackend {
    fun install(id: String, progress: (InstallProgress) -> Unit, cancel: Cancel): InstallResult

    /** 装没成（取消、出错）以后：删掉解到一半的 `<编号>.staging`（几十上百 MB；下次装总是重解），下好的包留着接着用。 */
    fun discardStaging(id: String)

    /** 发行版刚装好：没有正在用的就设成它，重写给核心的规格。 */
    fun installed(id: String)

    /** 这个发行版的包管理器装 Python、git 的那一段（[ToolsScript.script]）；不会装的是 null。 */
    fun toolsScript(id: String): String?

    /**
     * 在 [id] 的根文件系统里用 `/bin/sh -c` 跑 [script]，每一行输出（标准输出和标准错误合在一起）交给 [line]，交回退出码。
     * [cancel] 了要结束整个进程树。
     */
    fun run(id: String, script: String, line: (String) -> Unit, cancel: Cancel): Int
}

/**
 * 装 Linux 环境的那几件事：排队、一次做一件、进度、取消、结果。不碰 Android，JVM 测试守着；界面和前台服务读 [tasks]。
 *
 * - 同一个发行版同时只有一件；已经在排、在装的再点一次不另起。
 * - 一次只做一件，后来的排着（[TaskPhase.WAITING]）。
 * - 结束了的（装好、没成）留在 [tasks] 里给界面写结果，人看过了 [dismiss]；再装同一个时换掉。
 * - 进度最多每 [THROTTLE_MS] 交一次（换了一段的马上交），不让界面和通知被每 64 KB 一次的回调淹掉。
 *
 * [worker] 是做事的那条线程（设备上一条单独的线程；测试里直接在调用的线程上跑），[now] 是单调钟。
 */
class LinuxJobs(
    private val backend: LinuxBackend,
    private val worker: Executor,
    private val now: () -> Long,
) {
    private val _tasks = MutableStateFlow<List<LinuxTask>>(emptyList())

    /** 照开始的先后。 */
    val tasks: StateFlow<List<LinuxTask>> = _tasks.asStateFlow()

    private val lock = Any()
    private val cancels = HashMap<String, Cancel>()
    private var busy = false

    /** 正在做的那一件（排着的不算）。 */
    val current: LinuxTask? get() = _tasks.value.firstOrNull { it.active && it.phase != TaskPhase.WAITING }

    /** 装 [id]。已经在排、在装的不另起，交回 false。 */
    fun install(id: String, withTools: Boolean): Boolean = enqueue(LinuxTask(id, withTools))

    /** 给已经装好的 [id] 装 Python 和 git。 */
    fun setupTools(id: String): Boolean = enqueue(LinuxTask(id, withTools = true, toolsOnly = true))

    /** 取消 [id]：排着的直接拿掉；在做的停下（下载的留着接着下；解到一半的删掉；装包的结束进程）。 */
    fun cancel(id: String) {
        synchronized(lock) {
            val t = _tasks.value.firstOrNull { it.id == id && it.active } ?: return
            if (t.phase == TaskPhase.WAITING) _tasks.value = _tasks.value - t else cancels[id]?.cancel()
        }
    }

    /** 人看过结果了：拿掉 [id] 结束了的那一件。 */
    fun dismiss(id: String) {
        synchronized(lock) { _tasks.value = _tasks.value.filterNot { it.id == id && !it.active } }
    }

    fun isActive(id: String): Boolean = _tasks.value.any { it.id == id && it.active }

    private fun enqueue(task: LinuxTask): Boolean {
        synchronized(lock) {
            if (_tasks.value.any { it.id == task.id && it.active }) return false
            _tasks.value = _tasks.value.filterNot { it.id == task.id } + task.copy(since = now())
        }
        pump()
        return true
    }

    /** 没在做事时拿下一件排着的交给 [worker]。 */
    private fun pump() {
        val next = synchronized(lock) {
            if (busy) return
            val t = _tasks.value.firstOrNull { it.phase == TaskPhase.WAITING } ?: return
            busy = true
            val cancel = Cancel()
            cancels[t.id] = cancel
            t to cancel
        }
        worker.execute {
            try {
                work(next.first, next.second)
            } finally {
                synchronized(lock) {
                    cancels.remove(next.first.id)
                    busy = false
                }
                pump()
            }
        }
    }

    private fun work(start: LinuxTask, cancel: Cancel) {
        var task = start
        if (!task.toolsOnly) {
            task = publish(task.copy(phase = TaskPhase.DOWNLOAD, since = now()))
            var last = 0L
            val result = try {
                backend.install(task.id, { p ->
                    val next = when (p) {
                        is InstallProgress.Download -> task.copy(phase = TaskPhase.DOWNLOAD, done = p.done, total = p.total)
                        is InstallProgress.Unpack -> task.copy(phase = TaskPhase.UNPACK, done = p.bytes, total = p.expectedBytes)
                        InstallProgress.Finish -> task.copy(phase = TaskPhase.FINISH, done = 0, total = 0)
                    }
                    val stageChanged = next.phase != task.phase
                    val t = now()
                    task = if (stageChanged) next.copy(since = t) else next
                    if (stageChanged || t - last >= THROTTLE_MS) {
                        last = t
                        publish(task)
                    }
                }, cancel)
            } catch (e: RuntimeException) {
                InstallResult.Failed(FailureKind.UNPACK, "${e.javaClass.simpleName}: ${e.message}")
            }
            when (result) {
                is InstallResult.Failed -> {
                    val kind = if (cancel.requested) FailureKind.CANCELLED else result.kind
                    backend.discardStaging(task.id)
                    publish(task.copy(phase = TaskPhase.FAILED, failure = TaskFailure(install = kind, detail = result.detail), since = now()))
                    return
                }
                is InstallResult.Done -> backend.installed(task.id)
            }
            if (!task.withTools) {
                publish(task.copy(phase = TaskPhase.DONE, since = now()))
                return
            }
        }
        tools(task, cancel)
    }

    private fun tools(start: LinuxTask, cancel: Cancel) {
        val script = backend.toolsScript(start.id)
        if (script == null) {
            publish(start.copy(phase = TaskPhase.DONE, failure = TaskFailure(tools = ToolsFailure.UNSUPPORTED), since = now()))
            return
        }
        var task = publish(start.copy(phase = TaskPhase.TOOLS, tools = ToolsScript.Step(ToolsStage.INDEX, null, null), since = now()))
        val tail = ArrayDeque<String>()
        var last = 0L
        val code = try {
            backend.run(task.id, script, { line ->
                synchronized(tail) {
                    tail.addLast(line)
                    while (tail.size > TAIL) tail.removeFirst()
                }
                val step = ToolsScript.parse(task.tools!!, line)
                if (step == task.tools) return@run
                val stageChanged = step.stage != task.tools?.stage
                val t = now()
                task = task.copy(tools = step, since = if (stageChanged) t else task.since)
                if (stageChanged || t - last >= THROTTLE_MS) {
                    last = t
                    publish(task)
                }
            }, cancel)
        } catch (e: Exception) {
            synchronized(tail) { tail.addLast("${e.javaClass.simpleName}: ${e.message}") }
            -1
        }
        val lines = synchronized(tail) { tail.toList() }
        val failure = when {
            cancel.requested -> TaskFailure(tools = ToolsFailure.CANCELLED)
            code != 0 -> TaskFailure(tools = ToolsScript.classify(lines), detail = lines.takeLast(DETAIL_LINES).joinToString("\n"))
            else -> null
        }
        publish(task.copy(phase = TaskPhase.DONE, failure = failure, since = now()))
    }

    private fun publish(task: LinuxTask): LinuxTask {
        synchronized(lock) { _tasks.value = _tasks.value.map { if (it.id == task.id && it.active) task else it } }
        return task
    }

    companion object {
        const val THROTTLE_MS = 250L

        /** 记输出的最后几行（认失败的原因用）。 */
        private const val TAIL = 60

        /** 「详细信息」里给几行。 */
        private const val DETAIL_LINES = 8
    }
}
