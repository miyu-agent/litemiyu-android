package io.github.miyu_agent.litemiyu.linux

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.Executor

/** 卡住了没有（[LinuxTask.stalledFor]）和点「重试」重来（[LinuxJobs.restart]）。做事的线程换成调用的线程，后端是假的。 */
class LinuxJobsStallTest {
    private var clock = 1_000L
    private val log = ArrayList<String>()
    private val seen = ArrayList<LinuxTask>()

    /** [onInstall]、[onRun] 拿第几次调用（从 0 起），在里面推进度、点重试。 */
    private inner class Fake : LinuxBackend {
        var installs = 0
        var runs = 0
        var onInstall: (n: Int, progress: (InstallProgress) -> Unit, cancel: Cancel) -> InstallResult = { _, p, _ ->
            p(InstallProgress.Download(100, 100))
            InstallResult.Done(Installed("1", "a".repeat(64), 1))
        }
        var onRun: (n: Int, line: (String) -> Unit, cancel: Cancel) -> Int = { _, _, _ -> 0 }

        override fun install(id: String, progress: (InstallProgress) -> Unit, cancel: Cancel): InstallResult {
            log += "install $id"
            return onInstall(installs++, { progress(it); seen += jobs.tasks.value.first { t -> t.id == id } }, cancel)
        }

        override fun discardStaging(id: String) {
            log += "discard $id"
        }

        override fun installed(id: String) {
            log += "installed $id"
        }

        override fun toolsScript(id: String): String = "apt-get install python3 git"

        override fun run(id: String, script: String, line: (String) -> Unit, cancel: Cancel): Int {
            log += "run $id"
            return onRun(runs++, { line(it); seen += jobs.tasks.value.first { t -> t.id == id } }, cancel)
        }
    }

    private val backend = Fake()
    private val jobs = LinuxJobs(backend, Executor { it.run() }) { clock }

    @Test
    fun aDownloadWithoutNewBytesForFifteenSecondsIsStalled() {
        var checked = false
        backend.onInstall = { _, p, _ ->
            p(InstallProgress.Download(0, 1000))
            clock += 5_000
            p(InstallProgress.Download(300, 1000))
            val t = jobs.tasks.value.single()
            // 300 字节到的那一刻算有进展：从这一刻起数
            assertNull(t.stalledFor(clock + LinuxTask.STALL_DOWNLOAD_MS - 1))
            assertEquals(LinuxTask.STALL_DOWNLOAD_MS, t.stalledFor(clock + LinuxTask.STALL_DOWNLOAD_MS))
            checked = true
            InstallResult.Failed(FailureKind.NETWORK, "read timed out")
        }
        jobs.install("ubuntu", withTools = false)
        assertTrue(checked)
        val t = jobs.tasks.value.single()
        // 结束了的不算卡住；停在下载那一段，下了的 300 / 1000 留着
        assertNull(t.stalledFor(clock + 60_000))
        assertEquals(TaskPhase.DOWNLOAD, t.failure?.stage)
        assertEquals(300L to 1000L, TaskActions.kept(t))
    }

    @Test
    fun unpackingIsNeverCalledStalled() {
        backend.onInstall = { _, p, _ ->
            p(InstallProgress.Unpack(1, 10, 100))
            assertNull(jobs.tasks.value.single().stalledFor(clock + 600_000))
            InstallResult.Done(Installed("1", "a".repeat(64), 1))
        }
        jobs.install("ubuntu", withTools = false)
        assertEquals(TaskPhase.DONE, jobs.tasks.value.single().phase)
    }

    @Test
    fun aNewLineFromThePackageManagerCountsAsProgressButBlankOrRepeatedLinesDoNot() {
        backend.onRun = { _, line, _ ->
            line(ToolsScript.MARK_INDEX)
            clock += 50_000
            // 新的一行（还在更新软件列表，百分比没有）算有进展
            line("Get:1 http://deb.debian.org/debian trixie InRelease [140 kB] 中文 ✅")
            val at = clock
            var t = jobs.tasks.value.single()
            assertNull(t.stalledFor(clock + LinuxTask.STALL_TOOLS_MS - 1))
            assertNotNull(t.stalledFor(clock + LinuxTask.STALL_TOOLS_MS))
            // 空行、同一行再来一遍：不算（apk 连不上软件源时一直出空行）
            clock += 40_000
            line("")
            line("   ")
            line("Get:1 http://deb.debian.org/debian trixie InRelease [140 kB] 中文 ✅")
            t = jobs.tasks.value.single()
            assertNotNull(t.stalledFor(at + LinuxTask.STALL_TOOLS_MS))
            0
        }
        jobs.install("debian", withTools = true)
        assertNull(jobs.tasks.value.single().failure)
    }

    @Test
    fun retryWhileDownloadingReconnectsWithoutShowingAFailure() {
        backend.onInstall = { n, p, cancel ->
            p(InstallProgress.Download(if (n == 0) 400 else 1000, 1000))
            if (n == 0) {
                // 人点了「重试」：这一次停下（同取消），停好以后马上重来
                assertTrue(jobs.restart("ubuntu"))
                assertTrue(cancel.requested)
                InstallResult.Failed(FailureKind.CANCELLED, "cancelled")
            } else {
                InstallResult.Done(Installed("1", "a".repeat(64), 1))
            }
        }
        jobs.install("ubuntu", withTools = false)
        assertEquals(listOf("install ubuntu", "discard ubuntu", "install ubuntu", "installed ubuntu"), log)
        // 中间没有出过「没成」「已取消」
        assertFalse(seen.any { it.phase == TaskPhase.FAILED })
        val t = jobs.tasks.value.single()
        assertEquals(TaskPhase.DONE, t.phase)
        assertNull(t.failure)
    }

    @Test
    fun retryWhileInstallingToolsOnlyRerunsThePackageManager() {
        backend.onRun = { n, line, cancel ->
            line(ToolsScript.MARK_INDEX)
            if (n == 0) {
                assertTrue(jobs.restart("debian"))
                assertTrue(cancel.requested)
                -1
            } else {
                0
            }
        }
        jobs.install("debian", withTools = true)
        // 发行版只装了一次，包管理器跑了两次
        assertEquals(listOf("install debian", "installed debian", "run debian", "run debian"), log)
        val t = jobs.tasks.value.single()
        assertEquals(TaskPhase.DONE, t.phase)
        assertNull(t.failure)
        assertTrue(t.toolsOnly)
    }

    @Test
    fun retryOnSomethingThatIsNotRunningDoesNothing() {
        assertFalse(jobs.restart("ubuntu"))
        backend.onInstall = { _, _, _ -> InstallResult.Failed(FailureKind.NETWORK, "x") }
        jobs.install("ubuntu", withTools = false)
        assertFalse(jobs.restart("ubuntu"))
        assertEquals(TaskPhase.FAILED, jobs.tasks.value.single().phase)
    }

    @Test
    fun cancelAfterARetryStillCancels() {
        backend.onInstall = { n, p, cancel ->
            p(InstallProgress.Download(10, 1000))
            if (n == 0) jobs.restart("ubuntu") else jobs.cancel("ubuntu")
            assertTrue(cancel.requested)
            InstallResult.Failed(FailureKind.CANCELLED, "cancelled")
        }
        jobs.install("ubuntu", withTools = false)
        val t = jobs.tasks.value.single()
        assertEquals(FailureKind.CANCELLED, t.failure?.install)
        assertEquals(2, backend.installs)
    }
}
