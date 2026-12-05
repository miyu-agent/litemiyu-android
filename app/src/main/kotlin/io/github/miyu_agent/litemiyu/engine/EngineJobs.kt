package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.acp.AcpEvent
import io.github.miyu_agent.litemiyu.acp.JobList
import io.github.miyu_agent.litemiyu.acp.JobOutput
import io.github.miyu_agent.litemiyu.acp.RpcException
import io.github.miyu_agent.litemiyu.acp.jobEnded
import io.github.miyu_agent.litemiyu.acp.jobOutput
import io.github.miyu_agent.litemiyu.acp.listJobs
import io.github.miyu_agent.litemiyu.acp.stopAll
import io.github.miyu_agent.litemiyu.acp.stopJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// Engine 里的后台命令和子代理（docs/01 第十一节；界面 docs/02 第十六节）：每个会话一份列表（[Chat.jobs]），照核心的通知整份换掉，
// 开会话、载入、核心重起以后取一次。不在看的会话的也记着（没在内存里的先收下，同别的通知）。「在不在忙」只有一处：会话列表上的标记
// （[SessionActivity.jobs]），前台服务、唤醒锁、抽屉、删会话的确认都读它。和 Engine.kt 是一个东西，只是分开放；线程的规矩同 Engine。

/** 核心说某个会话的列表变了：整份换掉；在跑的个数变了，标记跟着换。 */
internal fun Engine.jobsArrived(event: AcpEvent.Jobs) {
    val chat = chatOf(event.sessionId) ?: adopt(event.sessionId)
    setJobs(chat, event.note.list)
}

internal fun Engine.setJobs(chat: Chat, list: JobList) {
    val before = chat.jobs.running
    chat.jobs = list
    followPeek(chat)
    if (chat === view) showJobs()
    if (list.running != before) markChanged()
}

/** 正在看的会话的列表交给页面。 */
internal fun Engine.showJobs() {
    val j = view.jobs
    if (j != _jobs.value) _jobs.value = j
}

/** 取一次会话 [chat] 的列表（开会话、载入以后；核心带这一样时）。取不到的照旧（下一条通知会带整份）。 */
internal suspend fun Engine.fetchJobs(chat: Chat) {
    if (!jobsOn) return
    val c = client ?: return
    val id = chat.id ?: return
    try {
        val list = c.listJobs(id)
        if (chat.id == id) setJobs(chat, list)
    } catch (e: Exception) {
        log("jobs/list $id failed: $e")
    }
}

/** 核心退出了：这一份里在跑的都不在了（新起的核心照日志会记成「上次退出时已停止」），列表清空，用到时再取。 */
internal fun Engine.jobsGone(chat: Chat) {
    if (chat.jobs != JobList.EMPTY) {
        chat.jobs = JobList.EMPTY
        if (chat === view) showJobs()
    }
}

/**
 * 取会话 [sessionId] 里任务 [job] 的输出（面板上展开着一行时，每秒一次；面板关了不取）。取不到交回 null。
 * 在 Engine 的线程上发，回答在调的协程里交回。
 */
suspend fun Engine.jobOutput(sessionId: String, job: String): JobOutput? = withContext(dispatcher) {
    val c = client ?: return@withContext null
    try {
        c.jobOutput(sessionId, job)
    } catch (e: Exception) {
        log("jobs/output $job failed: $e")
        null
    }
}

/** 面板开着、有子代理在跑时再取一次列表（子代理在做什么不发通知，docs/01 第十一节「列表的通知」）。 */
suspend fun Engine.refreshJobs(sessionId: String) = withContext(dispatcher) {
    chatOf(sessionId)?.let { fetchJobs(it) }
}

/**
 * 停下会话 [sessionId] 里的任务 [job]（界面先问过一句）。核心停完、回报写进会话才回；之后列表的通知会到。已经结束了的（停的那一刻它自己
 * 结束了）不算错，什么都不说；别的错交给 [jobNotes]。
 */
fun Engine.stopJob(sessionId: String, job: String) {
    scope.launch {
        val c = client ?: return@launch
        try {
            c.stopJob(sessionId, job)
        } catch (e: RpcException) {
            if (!e.jobEnded) _jobNotes.tryEmit(JobNote.Failed(e.message.orEmpty()))
            chatOf(sessionId)?.let { fetchJobs(it) }
        } catch (e: Exception) {
            _jobNotes.tryEmit(JobNote.Failed(e.message ?: e.javaClass.simpleName))
        }
    }
}

/**
 * 全部停下会话 [sessionId] 的：这一轮、后台命令、子代理、循环和定时触发（右侧边栏的「全部停止」先问过一句，`/stop` 不问，同终端；
 * docs/01 第十一节「全部停下」）。这一轮照 session/cancel 收尾（在等人回答的提问照规范回「取消」），之后每停下一条有一条列表的通知。
 * 排着的话留着不发，下次说话时一起发（同终端 `/stop`，[Hold.STOPPED]）。
 */
fun Engine.stopEverything(sessionId: String) {
    scope.launch {
        val c = client ?: return@launch
        val chat = chatOf(sessionId)
        if (chat != null && chat.session.running) {
            chat.takeBack = !chat.turnOutput && chat.wokeTurn == null && queues.of(sessionId).isEmpty
            chat.holdAfterStop = true
            replies.cancelSession(sessionId)
        } else if (chat != null) {
            queues.hold(sessionId, Hold.STOPPED)
            showQueue()
        }
        // 停了什么列表上看得见（每停下一条有一条通知），不另弹一句；没成的说核心的原话
        try {
            c.stopAll(sessionId)
        } catch (e: Exception) {
            _jobNotes.tryEmit(JobNote.Failed(e.message ?: e.javaClass.simpleName))
        }
    }
}

/** 停一个、全部停下没成（界面弹核心的原话）。 */
sealed interface JobNote {
    data class Failed(val message: String) : JobNote

    /** 核心的一句回执（`/loop` 开了、停了，docs/01 第二十节）：同终端弹一下。 */
    data class Said(val message: String) : JobNote
}

/** 正在看的会话里时间线上的一步 [stepId] 派出的任务（[JobLink]）；配不上的是 null。 */
suspend fun Engine.jobForStep(stepId: String): String? = withContext(dispatcher) {
    val steps = view.transcript.snapshot().filterIsInstance<ChatItem.Steps>().flatMap { it.steps }
    JobLink.jobOf(stepId, steps, view.jobs.jobs)
}

/**
 * 正在看的主会话这一刻的状态连它的消息（看着子代理的对话时页面上画的是子代理的那一份，右侧边栏要画的是主会话的：文件修改、循环，
 * docs/02 第十八节）。在 Engine 的线程上取。
 */
suspend fun Engine.mainSession(): OpenSession = withContext(dispatcher) { view.session.copy(items = view.transcript.snapshot()) }
