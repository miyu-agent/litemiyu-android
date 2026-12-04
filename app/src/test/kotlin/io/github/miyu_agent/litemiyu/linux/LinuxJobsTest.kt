package io.github.miyu_agent.litemiyu.linux

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.Executor

/** 装的那几件事：先后、进度、取消、失败的原因、Python 和 git。做事的线程换成调用的线程，后端是假的。 */
class LinuxJobsTest {
    private var clock = 0L
    private val log = ArrayList<String>()
    private val seen = ArrayList<LinuxTask>()

    private open inner class Fake : LinuxBackend {
        var result: InstallResult = InstallResult.Done(Installed("1", "a".repeat(64), 1))
        var steps: (progress: (InstallProgress) -> Unit, cancel: Cancel) -> Unit = { p, _ ->
            p(InstallProgress.Download(0, 100))
            p(InstallProgress.Download(100, 100))
            p(InstallProgress.Unpack(10, 50, 100))
            p(InstallProgress.Finish)
        }
        var script: String? = "apt-get install python3 git"
        var output = listOf(ToolsScript.MARK_INDEX, "Get:1 http://deb.debian.org/debian trixie InRelease", ToolsScript.MARK_INSTALL, "pmstatus:git:50:Unpacking git")
        var code = 0

        override fun install(id: String, progress: (InstallProgress) -> Unit, cancel: Cancel): InstallResult {
            log += "install $id"
            steps({ clock += 10; progress(it); seen += jobs.tasks.value.first { t -> t.id == id } }, cancel)
            return if (cancel.requested) InstallResult.Failed(FailureKind.CANCELLED, "cancelled") else result
        }

        override fun discardStaging(id: String) {
            log += "discard $id"
        }

        override fun installed(id: String) {
            log += "installed $id"
        }

        override fun toolsScript(id: String): String? = script

        override fun run(id: String, script: String, line: (String) -> Unit, cancel: Cancel): Int {
            log += "run $id"
            for (l in output) {
                clock += 300
                line(l)
                seen += jobs.tasks.value.first { it.id == id }
            }
            return code
        }
    }

    private val backend = Fake()
    private val jobs = LinuxJobs(backend, Executor { it.run() }) { clock }

    @Test
    fun installWithoutToolsEndsDone() {
        assertTrue(jobs.install("debian", withTools = false))
        val t = jobs.tasks.value.single()
        assertEquals(TaskPhase.DONE, t.phase)
        assertNull(t.failure)
        assertEquals(listOf("install debian", "installed debian"), log)
        // 走过的几段：下载、解包、收尾
        assertEquals(listOf(TaskPhase.DOWNLOAD, TaskPhase.UNPACK, TaskPhase.FINISH), seen.map { it.phase }.distinct())
        assertFalse(jobs.isActive("debian"))
        jobs.dismiss("debian")
        assertTrue(jobs.tasks.value.isEmpty())
    }

    @Test
    fun withToolsRunsThePackageManagerAndReadsItsProgress() {
        jobs.install("ubuntu", withTools = true)
        val t = jobs.tasks.value.single()
        assertEquals(TaskPhase.DONE, t.phase)
        assertNull(t.failure)
        assertEquals(listOf("install ubuntu", "installed ubuntu", "run ubuntu"), log)
        val tools = seen.filter { it.phase == TaskPhase.TOOLS }.mapNotNull { it.tools }
        assertEquals(ToolsStage.INSTALL, tools.last().stage)
        assertEquals(0.5f, tools.last().fraction!!, 0.001f)
        assertEquals("Get:1 http://deb.debian.org/debian trixie InRelease", tools.first { it.stage == ToolsStage.INDEX && it.line != null }.line)
    }

    @Test
    fun aFailedInstallSaysWhyAndCleansTheHalfUnpackedTree() {
        backend.result = InstallResult.Failed(FailureKind.NETWORK, "cannot open https://cdimage.ubuntu.com/…")
        jobs.install("ubuntu", withTools = true)
        val t = jobs.tasks.value.single()
        assertEquals(TaskPhase.FAILED, t.phase)
        assertEquals(FailureKind.NETWORK, t.failure!!.install)
        assertEquals(listOf("install ubuntu", "discard ubuntu"), log)
        // 再装同一个：换掉结束了的那件
        backend.result = InstallResult.Done(Installed("1", "a".repeat(64), 1))
        assertTrue(jobs.install("ubuntu", withTools = false))
        assertEquals(TaskPhase.DONE, jobs.tasks.value.single().phase)
    }

    @Test
    fun cancellingWhileDownloadingIsCancelledNotANetworkError() {
        backend.steps = { p, _ ->
            p(InstallProgress.Download(10, 100))
            jobs.cancel("alpine")
            p(InstallProgress.Download(20, 100))
        }
        backend.result = InstallResult.Failed(FailureKind.NETWORK, "Socket closed")
        jobs.install("alpine", withTools = true)
        val t = jobs.tasks.value.single()
        assertEquals(TaskPhase.FAILED, t.phase)
        assertEquals(FailureKind.CANCELLED, t.failure!!.install)
        assertTrue("discard alpine" in log)
        assertFalse(log.any { it.startsWith("run") })
    }

    @Test
    fun toolsFailuresKeepTheDistroAndTellWhy() {
        backend.output = listOf(ToolsScript.MARK_INDEX, "W: Failed to fetch http://archive.ubuntu.com/  Temporary failure resolving 'archive.ubuntu.com'", "E: Unable to locate package python3-venv")
        backend.code = 100
        jobs.install("ubuntu", withTools = true)
        val t = jobs.tasks.value.single()
        assertEquals(TaskPhase.DONE, t.phase)
        assertEquals(ToolsFailure.NETWORK, t.failure!!.tools)
        assertTrue(t.failure.detail.contains("Unable to locate package"))
        assertTrue("installed ubuntu" in log)
        // 只装 Python 和 git 的那一件：不再装发行版
        log.clear()
        backend.code = 0
        assertTrue(jobs.setupTools("ubuntu"))
        assertEquals(listOf("run ubuntu"), log)
        assertTrue(jobs.tasks.value.single().toolsOnly)
        assertNull(jobs.tasks.value.single().failure)
    }

    @Test
    fun aDistroWhosePackageManagerIsUnknownIsDoneWithoutTools() {
        backend.script = null
        jobs.install("arch", withTools = true)
        assertEquals(ToolsFailure.UNSUPPORTED, jobs.tasks.value.single().failure!!.tools)
        assertFalse(log.any { it.startsWith("run") })
    }

    @Test
    fun oneAtATimeTheRestWaitAndCanBeDropped() {
        var inner = false
        backend.steps = { p, _ ->
            p(InstallProgress.Download(1, 2))
            if (!inner) {
                inner = true
                // 装 Ubuntu 的时候又点了 Debian、Alpine：排着；同一个再点一次不另起
                assertTrue(jobs.install("debian", withTools = false))
                assertFalse(jobs.install("debian", withTools = false))
                assertFalse(jobs.install("ubuntu", withTools = false))
                assertTrue(jobs.install("alpine", withTools = false))
                assertEquals(listOf(TaskPhase.DOWNLOAD, TaskPhase.WAITING, TaskPhase.WAITING), jobs.tasks.value.map { it.phase })
                assertEquals("ubuntu", jobs.current!!.id)
                jobs.cancel("alpine")
                assertEquals(listOf("ubuntu", "debian"), jobs.tasks.value.map { it.id })
            }
        }
        jobs.install("ubuntu", withTools = false)
        assertEquals(listOf("install ubuntu", "installed ubuntu", "install debian", "installed debian"), log)
        assertTrue(jobs.tasks.value.all { it.phase == TaskPhase.DONE })
    }

    @Test
    fun progressIsThrottledButEveryNewStageShowsAtOnce() {
        backend.steps = { p, _ ->
            for (k in 0..100) p(InstallProgress.Download(k.toLong(), 100)) // 每次 10 毫秒：250 毫秒才交一次
            p(InstallProgress.Unpack(1, 1, 10))
        }
        jobs.install("ubuntu", withTools = false)
        // seen 是每次回调以后界面看得到的：数一数它变了几次
        val changes = seen.zipWithNext().count { (a, b) -> a != b }
        val downloads = seen.filter { it.phase == TaskPhase.DOWNLOAD }.distinct().size
        assertTrue("download published $downloads times", downloads in 3..8)
        assertTrue(changes < 12)
        // 换了一段（解包）的那一次马上就交了
        assertEquals(TaskPhase.UNPACK, seen.last().phase)
    }
}
