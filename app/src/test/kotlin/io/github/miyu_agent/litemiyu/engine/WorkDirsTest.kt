package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.CorePaths
import io.github.miyu_agent.litemiyu.acp.SessionInfo
import java.io.File
import java.nio.file.Files
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 新会话用哪个目录（有没有文件权限）、文件夹选择页的规则、权限变了时空的会话跟着换。 */
class WorkDirsTest {
    private val tmp: File = Files.createTempDirectory("workdirs").toFile().canonicalFile
    private val paths = CorePaths(File(tmp, "lib"), File(tmp, "data/files"), File(tmp, "data/cache"))
    private val shared = File(tmp, "storage/emulated/0").also { it.mkdirs() }

    @After
    fun cleanUp() {
        tmp.deleteRecursively()
    }

    @Test
    fun withPermissionNewSessionsWorkInTheLiteMiyuFolderOfSharedStorage() {
        val dirs = WorkDirs(paths) { shared }
        val dir = dirs.defaultDir()
        assertEquals(File(shared, "LiteMiyu").path, dir.path)
        assertTrue(dir.isDirectory)
        assertFalse(dirs.isPrivate(dir.path))
        // 已经有了就直接用。
        assertEquals(dir.path, dirs.defaultDir().path)
    }

    @Test
    fun withoutPermissionNewSessionsFallBackToThePrivateFolder() {
        val dirs = WorkDirs(paths) { null }
        val dir = dirs.defaultDir()
        assertEquals(File(tmp, "data/files/work").path, dir.path)
        assertTrue(dir.isDirectory)
        assertTrue(dirs.isPrivate(dir.path))
        assertNull(dirs.sharedDir())
    }

    @Test
    fun whenTheFolderCannotBeCreatedItFallsBackToThePrivateFolder() {
        // 共享存储下已经有一个叫 LiteMiyu 的文件（不是文件夹）：建不了，退回私有目录。
        File(shared, "LiteMiyu").writeText("not a folder")
        val dirs = WorkDirs(paths) { shared }
        assertEquals(dirs.privateDir.path, dirs.defaultDir().path)
    }

    @Test
    fun privateMeansInsideTheAppFilesDirOnly() {
        val dirs = WorkDirs(paths) { shared }
        assertTrue(dirs.isPrivate(paths.files.path))
        assertTrue(dirs.isPrivate(paths.files.path + "/work/sub"))
        assertFalse(dirs.isPrivate(paths.files.path + "-other"))
        assertFalse(dirs.isPrivate(shared.path))
    }

    @Test
    fun foldersListOnlyVisibleFoldersSortedByName() {
        for (n in listOf("b", "A", "中文📁", ".hidden", "c")) File(shared, n).mkdirs()
        File(shared, "file.txt").writeText("x")
        assertEquals(listOf("A", "b", "c", "中文📁"), Folders.list(shared)!!.map { it.name })
        assertNull(Folders.list(File(shared, "no-such-dir")))
    }

    @Test
    fun upStopsAtTheRootOfSharedStorage() {
        val sub = File(shared, "Download/x").also { it.mkdirs() }
        assertEquals(File(shared, "Download").path, Folders.up(sub, shared)!!.path)
        assertEquals(shared.path, Folders.up(File(shared, "Download"), shared)!!.path)
        assertNull(Folders.up(shared, shared))
        // 根以外的目录：往上到读得了的那一级。
        val outside = File(tmp, "data/files/work").also { it.mkdirs() }
        assertEquals(File(tmp, "data/files").path, Folders.up(outside, shared)!!.path)
    }

    @Test
    fun newFolderNames() {
        assertNull(Folders.nameProblem("报告 2026 📝"))
        assertEquals(Folders.NameProblem.EMPTY, Folders.nameProblem("  "))
        assertEquals(Folders.NameProblem.INVALID, Folders.nameProblem(".."))
        assertEquals(Folders.NameProblem.INVALID, Folders.nameProblem("a/b"))
        assertEquals(Folders.NameProblem.TOO_LONG, Folders.nameProblem("长".repeat(86)))
        assertNull(Folders.nameProblem("长".repeat(85)))
    }

    @Test
    fun recentDirsComeFromSessionsNewestFirstWithoutDuplicatesOrMissingOnes() {
        fun s(id: String, cwd: String, at: String?) = SessionInfo(id, cwd, null, at)
        val sessions = listOf(
            s("1", "/a", "2026-12-01T10:00:00Z"),
            s("2", "/b", "2026-12-03T10:00:00Z"),
            s("3", "/a", "2026-12-02T10:00:00Z"),
            s("4", "/gone", "2026-12-03T11:00:00Z"),
            s("5", "", "2026-12-03T12:00:00Z"),
            s("6", "/c", null),
        )
        assertEquals(listOf("/b", "/a", "/c"), Folders.recent(sessions) { it != "/gone" })
        val many = (1..9).map { s("$it", "/d$it", "2026-12-0${it}T00:00:00Z") }
        assertEquals(listOf("/d9", "/d8", "/d7", "/d6", "/d5"), Folders.recent(many) { true })
    }

    @Test
    fun anEmptySessionInTheOldDefaultMovesToTheNewDefault() = harness { h ->
        run {
            val peer = open()
            val shared = "/storage/emulated/0/LiteMiyu"
            defaultDir = shared
            engine.defaultDirChanged(EngineHarness.WORK)
            peer.expect("session/close").let { peer.result(it.get("id"), JSONObject()) }
            peer.expect("session/delete").let { peer.result(it.get("id"), JSONObject()) }
            val new = peer.expect("session/new")
            assertEquals(shared, new.getJSONObject("params").getString("cwd"))
            peer.result(new.get("id"), JSONObject().put("sessionId", "moved").put("configOptions", EngineHarness.OPTIONS))
            awaitOpen("moved") { it.sessionId == "moved" && it.cwd == shared }
        }
    }

    @Test
    fun aSessionWithContentOrAChosenDirStaysWhereItIs() = harness { h ->
        run {
            val peer = open()
            defaultDir = "/storage/emulated/0/LiteMiyu"
            // 当前会话不在旧的默认目录里（人自己选过）：不动。
            engine.defaultDirChanged("/somewhere/else")
            peer.expectNothing()
            // 说过话的：不动。
            assertTrue(engine.send("你好"))
            val prompt = peer.expect("session/prompt")
            peer.result(prompt.get("id"), JSONObject().put("stopReason", "end_turn"))
            awaitOpen("done") { !it.running }
            engine.defaultDirChanged(EngineHarness.WORK)
            peer.expectNothing()
            assertEquals(EngineHarness.SID, engine.open.value.sessionId)
        }
    }
}
