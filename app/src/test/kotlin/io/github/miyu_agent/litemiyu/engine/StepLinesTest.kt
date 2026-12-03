package io.github.miyu_agent.litemiyu.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 一步那一行写什么：叫法、次要的信息（路径相对于工作目录）、加减的行数。 */
class StepLinesTest {
    private val cwd = "/storage/emulated/0/LiteMiyu"

    private fun step(tool: String?, kind: StepKind, status: StepStatus = StepStatus.DONE, title: String = "", command: String? = null,
                     description: String? = null, path: String? = null, text: String = "", diffs: List<FileDiff> = emptyList(),
                     endedAt: Long? = 2, arg: String? = null) =
        Step("1/a", kind, tool, title, command, description, path, status, text, diffs, null, 1, endedAt, arg)

    private fun text(s: String, mono: Boolean = true) = Subject.Text(s, mono)

    @Test
    fun pathsAreRelativeToTheWorkingDirectory() {
        assertEquals(text("notes.md"), StepLines.relative("$cwd/notes.md", cwd))
        assertEquals(text("src/a b/c.kt"), StepLines.relative("$cwd/src/a b/c.kt", "$cwd/"))
        assertEquals(Subject.WorkDir, StepLines.relative(cwd, cwd))
        assertEquals(Subject.WorkDir, StepLines.relative("$cwd/", cwd))
        assertEquals(Subject.WorkDir, StepLines.relative(".", cwd))
        // 共享存储的另一种写法当成一样的。
        assertEquals(text("notes.md"), StepLines.relative("/sdcard/LiteMiyu/notes.md", cwd))
        // 工作目录以外的写完整路径；名字只是前缀相同的不算在里面。
        assertEquals(text("/storage/emulated/0/LiteMiyu2/x"), StepLines.relative("/storage/emulated/0/LiteMiyu2/x", cwd))
        assertEquals(text("/data/data/io.github.miyu_agent.litemiyu/files/work"),
            StepLines.relative("/data/data/io.github.miyu_agent.litemiyu/files/work", cwd))
        // 模型写的相对路径原样。
        assertEquals(text("docs/读我🙂.md"), StepLines.relative("./docs/读我🙂.md", cwd))
    }

    @Test
    fun commandsUseTheShortTitleAndShowTheCommand() {
        val titled = StepLines.of(step("shell", StepKind.COMMAND, command = "ls -la\npwd", description = "看看文件夹"), cwd)
        assertNull(titled.name)
        assertEquals("看看文件夹", titled.label)
        assertEquals(text("ls -la …"), titled.subject)
        assertEquals(StepIcon.COMMAND, titled.icon)
        // 有短标题的分两行：说明一行、命令一行。
        assertTrue(titled.stacked)
        val bare = StepLines.of(step("shell", StepKind.COMMAND, command = "date"), cwd)
        assertEquals(StepName.RUN, bare.name)
        assertEquals(text("date"), bare.subject)
        assertFalse(bare.stacked)
        // 只有短标题、没有命令的（规范的对端没给 rawInput）只写说明，一行。
        val noCommand = StepLines.of(step("shell", StepKind.COMMAND, description = "看看文件夹"), cwd)
        assertNull(noCommand.subject)
        assertFalse(noCommand.stacked)
    }

    @Test
    fun fileToolsCarryTheRelativePathAndTheLineCounts() {
        val diff = FileDiff("$cwd/notes.md", emptyList(), 7, 0)
        val write = StepLines.of(step("write", StepKind.EDIT, path = "$cwd/notes.md", diffs = listOf(diff)), cwd)
        assertEquals(StepName.WRITE, write.name)
        assertEquals(StepIcon.WRITE, write.icon)
        assertEquals(text("notes.md"), write.subject)
        assertEquals(7 to 0, write.added to write.removed)
        assertFalse(write.stacked)
        // 没写成的不写加减。
        val failed = StepLines.of(step("edit", StepKind.EDIT, StepStatus.FAILED, path = "$cwd/notes.md", diffs = listOf(diff)), cwd)
        assertEquals(StepName.EDIT, failed.name)
        assertEquals(0 to 0, failed.added to failed.removed)
        val read = StepLines.of(step("read", StepKind.READ, path = cwd), cwd)
        assertEquals(StepName.READ, read.name)
        assertEquals(Subject.WorkDir, read.subject)
    }

    @Test
    fun thoughtsShowTheLatestLineWhileRunningAndTheFirstWhenDone() {
        val t = "先看看文件夹。\n\n再决定怎么写。\n"
        val running = StepLines.of(step(null, StepKind.THOUGHT, StepStatus.RUNNING, text = t, endedAt = null), cwd)
        assertEquals(StepName.THINKING, running.name)
        assertEquals(text("再决定怎么写。", mono = false), running.subject)
        val done = StepLines.of(step(null, StepKind.THOUGHT, text = t), cwd)
        assertEquals(StepName.THOUGHT, done.name)
        assertEquals(text("先看看文件夹。", mono = false), done.subject)
    }

    @Test
    fun otherToolsUseTheTerminalNamesOrTheCoreTitle() {
        val history = StepLines.of(step("history", StepKind.OTHER, arg = "上次的 bug"), cwd)
        assertEquals(StepName.HISTORY, history.name)
        assertEquals(StepIcon.HISTORY, history.icon)
        assertEquals(text("上次的 bug", mono = false), history.subject)
        assertEquals(StepName.ASK, StepLines.of(step("ask_user", StepKind.OTHER), cwd).name)
        val unknown = StepLines.of(step("web_fetch", StepKind.OTHER, title = "Fetch example.com"), cwd)
        assertNull(unknown.name)
        assertEquals("Fetch example.com", unknown.label)
        assertEquals(StepIcon.TOOL, unknown.icon)
        assertEquals("query", StepLines.argOf("history"))
        assertNull(StepLines.argOf("ask_user"))
    }
}
