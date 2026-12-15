package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.acp.TurnUsage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 导出成 Markdown（[Export]）：写法照终端 `/export`，加上 miyu-web 的「带思考」「工具：一行、全文」。 */
class ExportTest {
    private val words = Export.Words(you = "你", reply = "回答", thought = "已思考", failed = "失败", refused = "未执行：")

    private fun step(id: String, kind: StepKind, title: String, text: String = "", command: String? = null, status: StepStatus = StepStatus.DONE,
        diffs: List<FileDiff> = emptyList(), refusal: String? = null) =
        Step(id, kind, if (kind == StepKind.THOUGHT) null else "shell", title, command, null, null, status, text, diffs, refusal, 0L, 1L)

    private val items = listOf(
        ChatItem.User("u1", "看看工作目录里有什么🙂\n再写一个文件", 0, files = listOf(SentFile("说明.txt", "/sdcard/LiteMiyu/附件/说明.txt", 12))),
        ChatItem.Steps("s1", listOf(
            step("t1", StepKind.THOUGHT, "", text = "先列一下目录。\n再写。"),
            step("c1", StepKind.COMMAND, "运行 ls -la /data/data/io.github.miyu_agent.litemiyu/files/work", text = "total 0\nnotes.md", command = "ls -la"),
            step("c2", StepKind.COMMAND, "运行 false", status = StepStatus.FAILED, command = "false"),
            step("c3", StepKind.COMMAND, "运行 rm -rf /sdcard", status = StepStatus.REFUSED, refusal = "删除共享存储", command = "rm -rf /sdcard"),
            step("e1", StepKind.EDIT, "写入 notes.md", diffs = listOf(FileDiff("/w/notes.md", listOf(DiffLine(DiffKind.ADDED, "# 笔记 ```")), 1, 0))),
        ), live = false),
        ChatItem.Footer("f1", 1L, "relay/opencode-go/deepseek-v4.1-flash", 8_400L, TurnOutcome.Done,
            TurnUsage(listOf("02:32", "relay/opencode-go/deepseek-v4.1-flash", "8.7s", "6.2k(C0%)"), null, null, null, null, null, null, null, null),
            answer = "都完成了：\n\n1. **当前文件夹**是空的。"),
        ChatItem.User("u2", "再来😀", 0),
        ChatItem.Footer("f2", 2L, "m", 1_000L, TurnOutcome.Failed("HTTP 429: Too Many Requests", "rate_limited"), answer = ""),
    )

    @Test
    fun lineModeLooksLikeTheTerminal() {
        val md = Export.markdown("旅行计划🧳", "01a23cdb-8461-78ae-aef4-ced5d0b2d3dc", items, Export.Options(thinking = false), words)
        val expected = """
            |# 旅行计划🧳
            |
            |## 你
            |
            |看看工作目录里有什么🙂
            |再写一个文件
            |
            |- 说明.txt
            |
            |## 回答
            |
            |- 运行 ls -la /data/data/io.github.miyu_agent.litemiyu/files/work
            |- 运行 false · 失败
            |- 运行 rm -rf /sdcard · 未执行：删除共享存储
            |- 写入 notes.md
            |
            |都完成了：
            |
            |1. **当前文件夹**是空的。
            |
            |<sub>02:32 · relay/opencode-go/deepseek-v4.1-flash · 8.7s · 6.2k(C0%)</sub>
            |
            |## 你
            |
            |再来😀
            |
            |> HTTP 429: Too Many Requests
            |
            |<sub>m · 1.0s</sub>
            |""".trimMargin()
        assertEquals(expected, md)
    }

    @Test
    fun thinkingAndFullToolsAreAdded() {
        val md = Export.markdown(null, "01a23cdb-8461-78ae-aef4-ced5d0b2d3dc", items, Export.Options(thinking = true, fullTools = true), words)
        assertTrue(md.startsWith("# 01a23cdb-8461-78ae-aef4-ced5d0b2d3dc\n"))
        assertTrue(md.contains("> **已思考**\n>\n> 先列一下目录。\n> 再写。\n"))
        assertTrue(md.contains("  ```sh\n  ls -la\n  ```\n  ```\n  total 0\n  notes.md\n  ```\n"))
        // 内容里有三个反引号的，围栏多加一个
        assertTrue(md.contains("  ````diff\n  --- /w/notes.md\n  +++ /w/notes.md\n  +# 笔记 ```\n  ````\n"))
    }

    @Test
    fun aRunningTurnEndsWithWhatIsAlreadyThere() {
        val running = listOf(ChatItem.User("u1", "写一篇长的", 0))
        val md = Export.markdown("长回答", "x", running, Export.Options(), words, pending = "第一段✍️")
        assertTrue(md.endsWith("## 回答\n\n第一段✍️\n"))
        assertFalse(md.contains("<sub>"))
    }

    @Test
    fun answeredQuestionsAreTheQuestionAndTheAnswer() {
        val asked = listOf(
            ChatItem.User("u1", "问我", 0),
            ChatItem.Asked("a1", AskRecord.Answered(listOf(
                AskRow("用哪种数据库？🗄\n说说你的考虑", "自己写的\n第二行", "补一句"),
                AskRow("给项目起个名字", null, null),
            ))),
        )
        val md = Export.markdown("提问", "x", asked, Export.Options(), words)
        assertTrue(md, md.contains("- 用哪种数据库？🗄 说说你的考虑 → 自己写的 第二行\n- 给项目起个名字 → —\n"))
    }

    @Test
    fun fileNamesFollowTheTitle() {
        assertEquals("旅行 计划 🧳", Export.fileBase("旅行/计划:🧳", "01a23cdb-8461-78ae-aef4-ced5d0b2d3dc"))
        assertEquals("litemiyu-session-d0b2d3dc", Export.fileBase(null, "01a23cdb-8461-78ae-aef4-ced5d0b2d3dc"))
        assertEquals("litemiyu-session-d0b2d3dc", Export.fileBase(" ... ", "01a23cdb-8461-78ae-aef4-ced5d0b2d3dc"))
        // 最多 80 个字（表情算一个，不切半个）
        val long = "😀".repeat(100)
        assertEquals("😀".repeat(80), Export.fileBase(long, "x"))
    }

    @Test
    fun callsMadeThroughACommandFollowItsLine() {
        // 经命令调的工具（[Step.inner]）接在外层那一行下面、缩进一格；写全文时各带自己的输出、改动
        val patch = Step("c1.i1", StepKind.EDIT, "apply_patch", "应用补丁", null, null, "/w/a.txt", StepStatus.DONE, "", listOf(FileDiff("/w/a.txt", listOf(DiffLine(DiffKind.ADDED, "你好🙂")), 1, 0)), null, 0L, 1L)
        val web = Step("c1.i2", StepKind.OTHER, "web", "web", null, null, null, StepStatus.FAILED, "没有网🌐", emptyList(), null, 0L, 1L)
        val outer = step("c1", StepKind.COMMAND, "探路", text = "好了", command = "litemiyu tool apply_patch < p; litemiyu tool web search 天气").copy(inner = listOf(patch, web))
        val chat = listOf(ChatItem.User("u1", "改一下🙂", 0), ChatItem.Steps("s1", listOf(outer), live = false), ChatItem.Footer("f1", 1L, "m", 1L, TurnOutcome.Done, answer = "好了"))
        val md = Export.markdown(null, "s", chat, Export.Options(thinking = false), words)
        assertTrue(md, md.contains("- 探路\n  - 应用补丁\n  - web · 失败\n"))
        val full = Export.markdown(null, "s", chat, Export.Options(thinking = false, fullTools = true), words)
        assertTrue(full, full.contains("    +你好🙂") && full.contains("    没有网🌐"))
    }
}
