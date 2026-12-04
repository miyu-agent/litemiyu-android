package io.github.miyu_agent.litemiyu.platform

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 唤醒锁和前台服务：每一条路径（结束、取消、核心死了、太久没新内容、应用重建、关掉）都放得掉。 */
class TurnGuardTest {
    private var clock = 0L
    private val events = mutableListOf<String>()
    private var held = false
    private var shown = false
    private var lastNote: WorkNote? = null

    private fun guard() = TurnGuard(
        lock = object : TurnGuard.Lock {
            override fun acquire(timeoutMs: Long) {
                events += "acquire $timeoutMs"
                held = true
            }

            override fun release() {
                events += "release"
                held = false
            }
        },
        foreground = object : TurnGuard.Foreground {
            override fun show(note: WorkNote) {
                events += "show ${note.title}"
                shown = true
                lastNote = note
            }

            override fun stop() {
                events += "stop"
                shown = false
            }
        },
        now = { clock },
    )

    @Test
    fun aTurnTakesTheLockAndTheServiceAndTheEndReleasesBoth() {
        val g = guard()
        g.onState(running = false, coreAlive = true, sessionTitle = null)
        assertTrue(events.isEmpty())
        g.onState(running = true, coreAlive = true, sessionTitle = "新会话")
        assertEquals(listOf("show 新会话", "acquire 600000"), events)
        assertTrue(held && shown && g.lockHeld && g.serviceOn)
        // 一轮正常结束（Engine 交出 running = false）。
        g.onState(running = false, coreAlive = true, sessionTitle = "起好的标题")
        assertFalse(held || shown || g.lockHeld || g.serviceOn || g.isActive)
        assertEquals(listOf("show 新会话", "acquire 600000", "release", "stop"), events)
    }

    @Test
    fun anOpenLoopKeepsTheServiceButNotTheLock() {
        // 循环开着、没在跑（docs/02 第二十三节）：服务留着（通知写着循环开着），不拿唤醒锁；到点开一轮时拿，那一轮完了放掉、服务照旧
        val g = guard()
        g.onState(running = false, coreAlive = true, sessionTitle = "盯着 CI🚀", count = 0, loops = 1)
        assertEquals(listOf("show 盯着 CI🚀"), events)
        assertTrue(shown && g.serviceOn && !g.lockHeld)
        g.onState(running = true, coreAlive = true, sessionTitle = "盯着 CI🚀", count = 1, loops = 0)
        assertTrue(g.lockHeld)
        g.onState(running = false, coreAlive = true, sessionTitle = "盯着 CI🚀", count = 0, loops = 1)
        assertTrue(shown && g.serviceOn && !g.lockHeld && !held)
        // 停了循环：全放掉
        g.onState(running = false, coreAlive = true, sessionTitle = null, count = 0, loops = 0)
        assertFalse(shown || g.serviceOn || g.isActive)
        // 核心不在了：循环跟着没了，也放掉
        g.onState(running = false, coreAlive = true, sessionTitle = "x", count = 0, loops = 1)
        g.onState(running = false, coreAlive = false, sessionTitle = "x", count = 0, loops = 1)
        assertFalse(shown || g.serviceOn)
    }

    @Test
    fun cancellingEndsTheTurnTheSameWay() {
        val g = guard()
        g.onState(true, true, null)
        clock += 5_000
        // 停止键：Engine 发 session/cancel，核心回 cancelled 以后交出 running = false。
        g.onState(false, true, null)
        assertFalse(held || shown)
    }

    @Test
    fun theCoreDyingReleasesEvenIfRunningIsStillSet() {
        val g = guard()
        g.onState(true, true, null)
        // 核心退出：状态先变成 Exited，running 还没来得及清。
        g.onState(running = true, coreAlive = false, sessionTitle = null)
        assertFalse(held || shown || g.isActive)
        // 核心重新起来以前再来的状态也不会重新拿。
        g.onState(running = true, coreAlive = false, sessionTitle = null)
        assertFalse(held || shown)
    }

    @Test
    fun tenMinutesWithoutNewContentReleasesTheLockButKeepsTheService() {
        val g = guard()
        g.onState(true, true, "t")
        clock += 9 * 60_000
        g.tick()
        assertTrue(held)
        clock += 60_000
        g.tick()
        assertFalse(held)
        assertTrue(shown)
        assertEquals("release", events.last())
        // 又有新内容：重新拿。
        clock += 1_000
        g.onState(true, true, "t")
        assertTrue(held)
        assertEquals("acquire 600000", events.last())
        // 结束时照样都放。
        g.onState(false, true, "t")
        assertFalse(held || shown)
    }

    @Test
    fun newContentKeepsPushingTheSystemTimeoutButNotOnEveryChunk() {
        val g = guard()
        g.onState(true, true, "t")
        repeat(50) {
            clock += 1_000
            g.onState(true, true, "t")
            g.tick()
        }
        // 50 秒里只在开始时拿了一次；过了一分钟再拿一次（把系统那边的超时往后推）。
        assertEquals(1, events.count { it.startsWith("acquire") })
        clock += 11_000
        g.onState(true, true, "t")
        assertEquals(2, events.count { it.startsWith("acquire") })
        // 一直有新内容的十几分钟里锁不会被放掉。
        repeat(15 * 60) {
            clock += 1_000
            g.onState(true, true, "t")
            g.tick()
        }
        assertTrue(held)
        assertFalse(events.contains("release"))
    }

    @Test
    fun aNewTitleUpdatesTheNotificationOnly() {
        val g = guard()
        g.onState(true, true, null)
        g.onState(true, true, "起好的标题")
        assertEquals(listOf("show null", "acquire 600000", "show 起好的标题"), events)
    }

    @Test
    fun aRebuiltAppStartsWithNothingHeldAndShutdownReleasesEverything() {
        // 进程被系统结束、重新起来：新的 TurnGuard 什么都没拿，空闲的状态什么都不做。
        val fresh = guard()
        assertFalse(fresh.lockHeld || fresh.serviceOn)
        fresh.onState(false, false, null)
        fresh.tick()
        fresh.shutdown()
        assertTrue(events.isEmpty())
        // 一轮跑着的时候关掉（Engine 关了）。
        fresh.onState(true, true, null)
        fresh.shutdown()
        assertFalse(held || shown)
        assertEquals(listOf("show null", "acquire 600000", "release", "stop"), events)
    }

    @Test
    fun installingTheLinuxEnvironmentKeepsTheServiceWithoutACoreAndEndsWithIt() {
        val g = guard()
        val ubuntu = io.github.miyu_agent.litemiyu.linux.Localized("Ubuntu", "Ubuntu")
        val note = InstallNote(ubuntu, io.github.miyu_agent.litemiyu.linux.TaskPhase.DOWNLOAD, null, 12, toolsOnly = false)
        // 核心还没起来（或者退出了）也要留着：装不靠核心
        g.onState(running = false, coreAlive = false, sessionTitle = null, count = 0, install = note)
        assertTrue(shown && held)
        assertEquals(listOf("acquire ${TurnGuard.IDLE_LIMIT_MS}", "show null").sorted(), events.sorted())
        // 进度变了换通知上写的，不重新起
        g.onState(running = false, coreAlive = false, sessionTitle = null, count = 0, install = note.copy(percent = 40))
        assertFalse("stop" in events)
        // 一轮开始又结束，装的还在：服务留着
        g.onState(running = true, coreAlive = true, sessionTitle = "修 bug 🐛", count = 1, sessionId = "s1", install = note.copy(percent = 60))
        g.onState(running = false, coreAlive = true, sessionTitle = null, count = 0, install = note.copy(percent = 70))
        assertTrue(shown && held)
        // 装完了：都放掉
        g.onState(running = false, coreAlive = true, sessionTitle = null, count = 0, install = null)
        assertFalse(shown || held)
    }

    @Test
    fun theNotificationOffersStopLoopForTheOneLoopingSession() {
        fun act(vararg a: Pair<String, io.github.miyu_agent.litemiyu.engine.SessionActivity>) = WorkNote.of(mapOf(*a))!!
        val loop = io.github.miyu_agent.litemiyu.engine.SessionActivity(title = "盯着 CI🚀", looping = true, loopNext = 1L)
        // 只开着循环的一个会话：带「停止循环」，写的是循环
        val idle = act("s1" to loop)
        assertTrue(idle.canStopLoop)
        assertFalse(idle.loopOnce)
        assertEquals("s1", idle.sessionId)
        // 到点那一轮在跑：「正在工作」那条，「停止」之外也带「停止循环」
        val ticking = act("s1" to loop.copy(running = true))
        assertTrue(ticking.canStopLoop)
        assertEquals(1, ticking.count)
        // AI 定的一次：写「取消定时触发」
        assertTrue(act("s1" to loop.copy(loopOnce = true)).loopOnce)
        // 两个会话开着循环、或者在跑的那个没开循环：不带（同「停止」：不一下全停，点了进应用）
        assertFalse(act("s1" to loop, "s2" to loop.copy(title = "看日志📜")).canStopLoop)
        assertFalse(act("s1" to loop, "s2" to io.github.miyu_agent.litemiyu.engine.SessionActivity(running = true, title = "别的")).canStopLoop)
        // 经 TurnGuard 交给通知的也带着
        val g = guard()
        g.onState(running = false, coreAlive = true, sessionTitle = "盯着 CI🚀", count = 0, sessionId = "s1", loops = 1, looping = true)
        assertTrue(shown)
        assertTrue(lastNote!!.canStopLoop)
    }
}
