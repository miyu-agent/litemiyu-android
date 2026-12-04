package io.github.miyu_agent.litemiyu.platform

import io.github.miyu_agent.litemiyu.linux.DistroTable
import io.github.miyu_agent.litemiyu.linux.LinuxTask
import io.github.miyu_agent.litemiyu.linux.Localized
import io.github.miyu_agent.litemiyu.linux.TaskPhase
import io.github.miyu_agent.litemiyu.linux.ToolsStage

/**
 * 一轮在跑的时候让系统知道「这个进程在做用户看得见的事」：起前台服务、拿 `PARTIAL_WAKE_LOCK`（屏幕灭了 CPU 不睡，
 * 不然网络会停住）；所有会话都空闲了（这一轮结束、取消了、核心不在了）就停服务、放锁。不碰 Android 的接口，
 * JVM 单元测试测每一条路径（[Lock]、[Foreground] 在测试里换成假的）。
 *
 * 保险：
 * - 超过 [idleLimitMs] 没有任何新内容（[tick] 里查）就放掉唤醒锁（服务留着，通知还在）；有了新内容再拿。
 * - 拿锁一律带超时（[Lock.acquire] 的 `timeoutMs` = [idleLimitMs]），就算这里漏了一条路，系统到点也会放。
 *   有新内容时最多每 [REFRESH_MS] 重新拿一次，把系统的超时往后推。
 * - 进程没了，锁和服务都跟着没了；新进程里的 TurnGuard 从「什么都没拿」开始。
 *
 * 只在一条线程（主线程）上调。
 */
class TurnGuard(
    private val lock: Lock,
    private val foreground: Foreground,
    private val now: () -> Long,
    val idleLimitMs: Long = IDLE_LIMIT_MS,
) {
    interface Lock {
        /** 拿锁（不计次数：再拿一次只是把超时往后推）。 */
        fun acquire(timeoutMs: Long)
        fun release()
    }

    interface Foreground {
        /** 起前台服务（或者换通知上写的：在跑的会话的标题、几个会话在跑）。 */
        fun show(note: WorkNote)
        fun stop()
    }

    var lockHeld = false
        private set
    var serviceOn = false
        private set

    private var active = false
    private var note: WorkNote? = null
    private var lastProgress = 0L
    private var lastAcquire = 0L

    /**
     * Engine 交出了新的状态（每次都算有新内容）。[running]：有一轮在跑（任何一个会话）；[coreAlive]：核心握过手、还在；
     * [sessionTitle]：通知上显示的会话标题（一个会话在跑时）；[count]：几个会话在跑；[sessionId]：只有一个在跑时是它。
     */
    fun onState(
        running: Boolean,
        coreAlive: Boolean,
        sessionTitle: String?,
        count: Int = 1,
        sessionId: String? = null,
        turn: Boolean = true,
        install: InstallNote? = null,
        loops: Int = 0,
        looping: Boolean = false,
        loopOnce: Boolean = false,
    ) {
        val sessions = (running || loops > 0) && coreAlive
        // 只开着循环、没有在跑的：服务留着，唤醒锁不拿（到点开一轮时才拿；屏幕灭了手机睡着，循环照不算睡眠的钟晚到，docs/01 第二十节第三小节）
        val wantLock = running && count > 0 || install != null
        // 装 Linux 环境不靠核心：核心不在也要留着服务和锁
        val now = WorkNote(if (sessions) count else 0, sessionTitle.takeIf { sessions }, sessionId.takeIf { sessions }, turn, install, if (sessions) loops else 0, sessions && looping, sessions && looping && loopOnce)
        val t = now()
        if (!sessions && install == null) {
            if (active) stopAll()
            return
        }
        lastProgress = t
        if (!active) {
            active = true
            note = now
            foreground.show(now)
            serviceOn = true
            if (wantLock) take(t)
            return
        }
        if (now != note) {
            note = now
            foreground.show(now)
        }
        if (!wantLock) {
            if (lockHeld) {
                lock.release()
                lockHeld = false
            }
            return
        }
        if (!lockHeld || t - lastAcquire >= REFRESH_MS) take(t)
    }

    /** 定时调（[TICK_MS]）：超过 [idleLimitMs] 没有新内容就放掉唤醒锁。 */
    fun tick() {
        if (lockHeld && now() - lastProgress >= idleLimitMs) {
            lock.release()
            lockHeld = false
        }
    }

    /** 不管在不在跑，全都放掉（Engine 关了、应用要退出）。 */
    fun shutdown() {
        if (active || lockHeld || serviceOn) stopAll()
    }

    val isActive: Boolean get() = active

    private fun take(t: Long) {
        lock.acquire(idleLimitMs)
        lockHeld = true
        lastAcquire = t
    }

    private fun stopAll() {
        active = false
        if (lockHeld) {
            lock.release()
            lockHeld = false
        }
        if (serviceOn) {
            foreground.stop()
            serviceOn = false
        }
    }

    companion object {
        /** 没有新内容多久放掉唤醒锁：10 分钟（派工单定的）。 */
        const val IDLE_LIMIT_MS = 10 * 60_000L

        /** 有新内容时最多多久重新拿一次锁（把系统那边的超时往后推）。 */
        const val REFRESH_MS = 60_000L

        /** 查「没有新内容」的间隔。 */
        const val TICK_MS = 30_000L
    }
}

/**
 * 「正在工作」的通知上写什么：[count] 个会话在跑；只有一个时是它的标题 [title] 和编号 [sessionId]（「停止」停它）。
 * [install]：正在装 Linux 环境（同一个前台服务、同一条通知，docs/03 第六节）。
 */
data class WorkNote(
    val count: Int,
    val title: String?,
    val sessionId: String?,
    val turn: Boolean = true,
    val install: InstallNote? = null,
    /** 只开着循环、挂着定时触发（没在跑）的会话有几个（docs/02 第二十三节）：前台服务留着、通知上写着，不拿唤醒锁。 */
    val loops: Int = 0,
    /** 通知上写着的那一个会话（[sessionId]）开着循环、挂着定时触发：通知上带「停止循环」（通知是在应用外面唯一看得到循环的地方）。 */
    val looping: Boolean = false,
    /** 挂着的是 AI 定的一次定时触发：动作写「取消定时触发」。 */
    val loopOnce: Boolean = false,
) {
    /** 通知上带不带「停止循环」：写着的就是那一个会话（一个在跑，或者没在跑的只有一个开着循环），它开着循环。 */
    val canStopLoop: Boolean get() = looping && sessionId != null && (count == 1 || count == 0 && loops == 1)

    companion object {
        /**
         * 照会话列表上的标记（[io.github.miyu_agent.litemiyu.engine.Engine.activity]）：在忙的（一轮在跑，或者后台还有在跑的）有几个、只有一个时
         * 是哪个、它有没有一轮在跑（[turn]：通知上的「停止」只停这一轮，只有后台任务在跑的不带它）。没有在忙的、也没有开着循环的交回 null。
         * 只开着循环的（[loops]）：到点会自己开一轮、自己花钱，前台服务留着（系统不大会把进程冻住），通知上写着（用户要知道）。
         */
        fun of(activity: Map<String, io.github.miyu_agent.litemiyu.engine.SessionActivity>): WorkNote? {
            val busy = activity.filterValues { it.busy }
            val loops = activity.filterValues { !it.busy && it.looping }
            if (busy.isEmpty() && loops.isEmpty()) return null
            val one = busy.entries.singleOrNull() ?: loops.entries.singleOrNull()?.takeIf { busy.isEmpty() }
            return WorkNote(busy.size, one?.value?.title, one?.key, one?.value?.running ?: true, loops = loops.size, looping = one?.value?.looping == true, loopOnce = one?.value?.loopOnce == true)
        }
    }
}

/**
 * 通知上写的装 Linux 环境：哪一个（[name]，英文、中文各一份）、走到哪（[phase]、装 Python 和 git 时的 [stage]）、这一段的百分比（不知道的是 null）。
 * 百分比取整：通知最多换一百次，不是每 64 KB 一次。
 */
data class InstallNote(
    val name: Localized,
    val phase: TaskPhase,
    val stage: ToolsStage?,
    val percent: Int?,
    val toolsOnly: Boolean,
) {
    companion object {
        fun of(task: LinuxTask?, table: DistroTable): InstallNote? {
            if (task == null || !task.active) return null
            val distro = table[task.id] ?: return null
            val stage = if (task.phase == TaskPhase.TOOLS) task.tools?.stage else null
            return InstallNote(distro.name, task.phase, stage, task.fraction?.let { (it * 100).toInt() }, task.toolsOnly)
        }
    }
}
