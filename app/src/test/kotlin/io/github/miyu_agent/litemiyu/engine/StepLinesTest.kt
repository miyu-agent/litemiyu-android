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
    fun commandsUseTheShortTitleAsTheNameAndListTheCommandBelow() {
        val titled = StepLines.of(step("shell", StepKind.COMMAND, command = "ls -la\npwd", description = "看看文件夹"), cwd)
        assertNull(titled.name)
        assertEquals("看看文件夹", titled.label)
        assertTrue(titled.titled)
        assertNull(titled.subject)
        assertEquals(StepIcon.COMMAND, titled.icon)
        val bare = StepLines.of(step("shell", StepKind.COMMAND, command = "date"), cwd)
        assertEquals(StepName.RUN, bare.name)
        assertFalse(bare.titled)
    }

    @Test
    fun failedAndRefusedStepsUseTheErrorIconAndSayNotRun() {
        val failed = StepLines.of(step("shell", StepKind.COMMAND, StepStatus.FAILED, command = "false"), cwd)
        assertTrue(failed.failed)
        assertEquals(StepIcon.FAILED, failed.icon)
        val refused = StepLines.of(step("shell", StepKind.COMMAND, StepStatus.REFUSED, command = "rm -rf ~"), cwd)
        assertTrue(refused.failed)
        assertEquals(Said.NotRun, refused.said)
    }

    @Test
    fun fileToolsCarryTheRelativePathAndTheLineCounts() {
        val diff = FileDiff("$cwd/notes.md", emptyList(), 7, 0)
        val write = StepLines.of(step("write", StepKind.EDIT, path = "$cwd/notes.md", diffs = listOf(diff)), cwd)
        assertEquals(StepName.WRITE, write.name)
        assertEquals(StepIcon.WRITE, write.icon)
        assertEquals(text("notes.md"), write.subject)
        assertEquals(7 to 0, write.added to write.removed)
        // 没写成的不写加减。
        val failed = StepLines.of(step("edit", StepKind.EDIT, StepStatus.FAILED, path = "$cwd/notes.md", diffs = listOf(diff)), cwd)
        assertEquals(StepName.EDIT, failed.name)
        assertEquals(0 to 0, failed.added to failed.removed)
        val read = StepLines.of(step("read", StepKind.READ, path = cwd), cwd)
        assertEquals(StepName.READ, read.name)
        assertEquals(Subject.WorkDir, read.subject)
        assertNull(read.said)
        // 读图片：核心把那一句当结果的字给，写在后面；读别的文件，结果是内容，不写。
        val image = StepLines.of(step("read", StepKind.READ, path = "$cwd/图/猫🐱.PNG", text = "图片 1100×734"), cwd)
        assertEquals(Said.Text("图片 1100×734"), image.said)
        assertTrue(StepLines.isImage("/a/b.jpeg"))
        assertFalse(StepLines.isImage("/a.png/b"))
        assertNull(StepLines.of(step("read", StepKind.READ, path = "$cwd/a.txt", text = "一行"), cwd).said)
    }

    @Test
    fun thoughtsPeekAtTheEndWithoutMarkdown() {
        val running = StepLines.of(step(null, StepKind.THOUGHT, StepStatus.RUNNING, text = "想", endedAt = null), cwd)
        assertEquals(StepName.THINKING, running.name)
        assertEquals(StepName.THOUGHT, StepLines.of(step(null, StepKind.THOUGHT, text = "想"), cwd).name)
        assertEquals("先看看 文件夹。 再决定", StepLines.peek("## 先看看\n\n- **文件夹**。\n再决定"))
        assertEquals("看 链接 和 code", StepLines.plainMarkdown("看 [链接](https://example.com) 和 `code`"))
        // 长的只留末尾，打头「…」；截在英文词中间的那半个词不要。
        val long = "a".repeat(10) + " " + "word ".repeat(40) + "结尾🙂"
        val p = StepLines.peek(long)
        assertTrue(p.startsWith("…"))
        assertTrue(p.endsWith("结尾🙂"))
        assertTrue(p.length <= StepLines.PEEK_CHARS + 1)
        assertFalse(p.startsWith("…ord"))
    }

    @Test
    fun peekTailTakesOnlyTheEndAndSaysWhetherMoreIsBefore() {
        // 整段放得下：同 peek，前面没有别的
        assertEquals(StepLines.Peek("先想一下🙂", false), StepLines.peekTail("**先想一下**🙂", 20))
        // 要 6 个：「…」加末尾 5 个，前面还有
        val p = StepLines.peekTail("第一段很长很长的思考。\n\n第二段结尾🙂", 6)
        assertTrue(p.cut)
        assertEquals("…段结尾🙂", p.text)
        // 看的那一截被截过（只看末尾 4 倍个字），处理完不长也算前面还有
        val marks = "`".repeat(30) + "尾"
        val q = StepLines.peekTail(marks, 4)
        assertTrue(q.cut)
        assertEquals("尾", q.text)
        // 要的个数照 PEEK_CHARS 封顶：和 peek 一样
        val long = "word ".repeat(100) + "结尾🙂"
        assertEquals(StepLines.peek(long), StepLines.peekTail(long, 1000).text)
        assertEquals(StepLines.peek(long), StepLines.peekTail(long, StepLines.PEEK_CHARS).text)
    }

    @Test
    fun otherToolsUseTheTerminalNamesOrTheCoreTitle() {
        val history = StepLines.of(step("history", StepKind.OTHER, arg = "上次的 bug"), cwd)
        assertEquals(StepName.HISTORY, history.name)
        assertEquals(StepIcon.HISTORY, history.icon)
        assertEquals(text("上次的 bug"), history.subject)
        assertEquals(StepName.ASK, StepLines.of(step("ask_user", StepKind.OTHER), cwd).name)
        val unknown = StepLines.of(step("web_fetch", StepKind.OTHER, title = "Fetch example.com"), cwd)
        assertNull(unknown.name)
        assertEquals("Fetch example.com", unknown.label)
        assertEquals(StepIcon.TOOL, unknown.icon)
        assertEquals("query", StepLines.argOf("history"))
        assertNull(StepLines.argOf("ask_user"))
    }
}
