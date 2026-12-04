package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.acp.SessionUpdate
import io.github.miyu_agent.litemiyu.markdown.Inline
import io.github.miyu_agent.litemiyu.markdown.MdBlock
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 把真核心发来的行（`src/test/resources/acp/` 下的抄录）一条一条喂给 [Transcript]，核对得到的消息列表：每一行、时间线的
 * 每一步、脚注、结束的原因。h7 的抄录是对着扩充过的假模型（tools/fake-model-scenes.py）演的九个场面。
 */
class RecordedScenesTest {
    private var now = 1_000L
    private val clock = { now }

    /** 抄录按「# --- 名字 ---」分段，每段喂进一个新的 Transcript，交回结束时的快照。 */
    private fun scenes(resource: String): Map<String, List<ChatItem>> {
        val text = javaClass.getResourceAsStream(resource)!!.bufferedReader(Charsets.UTF_8).readText()
        val out = LinkedHashMap<String, List<ChatItem>>()
        var name = ""
        var t = Transcript(clock)
        var promptId = -1L
        fun close() {
            if (name.isNotEmpty()) out[name] = t.snapshot()
        }
        for (line in text.lines()) {
            now += 10
            when {
                line.startsWith("# --- ") -> {
                    close()
                    name = line.removePrefix("# --- ").removeSuffix(" ---")
                    t = Transcript(clock)
                }
                line.startsWith("> ") -> {
                    val m = JSONObject(line.substring(2))
                    if (m.optString("method") == "session/prompt") {
                        promptId = m.getLong("id")
                        val words = m.getJSONObject("params").getJSONArray("prompt").getJSONObject(0).getString("text")
                        t.userMessage(words, live = true)
                    }
                }
                line.startsWith("< ") -> {
                    val m = JSONObject(line.substring(2))
                    if (m.optString("method") == "session/update") {
                        Updates.apply(SessionUpdate.parse(m.getJSONObject("params").getJSONObject("update")), t, clock = clock)
                        // 流式中途也取快照（照 Engine 的节流），核对增量的结果和最后一样。
                        if (now % 30 == 0L) t.snapshot()
                    } else if (m.has("id") && m.optLong("id") == promptId) {
                        val outcome = if (m.has("error")) {
                            val e = m.getJSONObject("error")
                            TurnOutcome.Failed(e.getString("message"), e.optJSONObject("data")?.optString("class"))
                        } else when (m.getJSONObject("result").getString("stopReason")) {
                            "cancelled" -> TurnOutcome.Cancelled
                            else -> TurnOutcome.Done
                        }
                        t.finishTurn(outcome, "fake/m1")
                    }
                }
            }
        }
        close()
        return out
    }

    private val all by lazy { scenes("/acp/h7-scenes-emu.txt") }

    private fun steps(items: List<ChatItem>) = items.filterIsInstance<ChatItem.Steps>().flatMap { it.steps }
    private fun footer(items: List<ChatItem>) = items.last() as ChatItem.Footer

    @Test
    fun toolsScene() {
        val items = all.getValue("SCENE-TOOLS")
        assertTrue(items[0] is ChatItem.User)
        val segment = items[1] as ChatItem.Steps
        assertEquals(false, segment.live)
        val s = segment.steps
        assertEquals(listOf(StepKind.THOUGHT, StepKind.COMMAND, StepKind.EDIT, StepKind.EDIT, StepKind.READ), s.map { it.kind })
        assertTrue(s.all { it.status == StepStatus.DONE })
        assertEquals("先跑命令看看输出🤔", s[0].text)
        assertEquals("打印 300 行", s[1].description)
        assertEquals(300, s[1].text.trimEnd().lines().size)
        assertTrue(s[1].command!!.startsWith("i=1; while"))
        assertEquals("/data/local/tmp/lma/h7rec/work/scene-demo.txt", s[2].path)
        assertEquals(3, s[2].diffs.single().added)
        assertEquals(0, s[2].diffs.single().removed)
        val edit = s[3].diffs.single()
        assertEquals(2 to 1, edit.added to edit.removed)
        assertEquals(DiffLine(DiffKind.REMOVED, "第二行 🙂"), edit.lines[0])
        assertTrue(s[4].text.contains("2\t第二行改过了 ✅"))
        val tally = Tally.of(s, now)
        assertEquals(listOf(1, 2, 1, 1, 0), listOf(tally.commands, tally.edits, tally.tools, tally.thoughts, tally.errors))
        assertEquals(5 to 1, tally.added to tally.removed)
        assertEquals("打印 300 行", tally.commandTitle)
        // 一轮结束以后这一段标成「这一轮结束了」（界面上自动收起）。
        assertEquals(false, segment.turnRunning)
        // 每一步那一行：思考、命令（短标题、命令本身）、写入、编辑、读取（相对于工作目录的路径、加减的行数）。
        val lines = s.map { StepLines.of(it, "/data/local/tmp/lma/h7rec/work") }
        assertEquals(listOf(StepIcon.THINK, StepIcon.COMMAND, StepIcon.WRITE, StepIcon.EDIT, StepIcon.READ), lines.map { it.icon })
        assertEquals(listOf(StepName.THOUGHT, null, StepName.WRITE, StepName.EDIT, StepName.READ), lines.map { it.name })
        assertEquals("打印 300 行", lines[1].label)
        assertEquals(Subject.Text("scene-demo.txt", true), lines[2].subject)
        assertEquals(listOf(0 to 0, 0 to 0, 3 to 0, 2 to 1, 0 to 0), lines.map { it.added to it.removed })
        // 回答在时间线后面，最后是脚注。
        assertTrue(items[2] is ChatItem.Answer)
        assertTrue(items.filterIsInstance<ChatItem.Answer>().none { it.live })
        assertEquals(TurnOutcome.Done, footer(items).outcome)
        assertEquals("fake/m1", footer(items).model)
    }

    @Test
    fun refusedAndFailedCommands() {
        val refused = steps(all.getValue("SCENE-DANGER")).single()
        assertEquals(StepStatus.REFUSED, refused.status)
        assertEquals("rm -rf ~", refused.command)
        assertTrue(refused.refusal!!.startsWith("this command would delete the home directory"))
        assertEquals(1, Tally.of(listOf(refused), now).errors)

        val failed = steps(all.getValue("SCENE-FAIL")).single()
        assertEquals(StepStatus.FAILED, failed.status)
        assertNull(failed.refusal)
        assertTrue(failed.text.contains("Exit code 1"))
    }

    @Test
    fun thinkingScene() {
        val items = all.getValue("SCENE-THINK")
        val thought = steps(items).single()
        assertEquals(StepKind.THOUGHT, thought.kind)
        assertTrue(thought.text.startsWith("先想一想这个问题🤔。"))
        assertTrue(thought.text.endsWith("选最简单的那种。"))
        val answer = items.filterIsInstance<ChatItem.Answer>().single().block as MdBlock.Paragraph
        assertTrue(Inline.Bold(listOf(Inline.Text("42"))) in answer.inlines)
        val tally = Tally.of(steps(items), now)
        assertEquals(0, tally.doers)
        assertEquals(1, tally.thoughts)
    }

    @Test
    fun askScene() {
        val s = steps(all.getValue("SCENE-ASK")).single()
        assertEquals("ask_user", s.tool)
        assertEquals(StepKind.OTHER, s.kind)
        assertEquals(StepStatus.DONE, s.status)
        assertTrue(s.text.contains("小米🙂"))
    }

    @Test
    fun providerErrorsEndTheTurn() {
        val f500 = footer(all.getValue("SCENE-500")).outcome as TurnOutcome.Failed
        assertEquals("retryable", f500.errorClass)
        assertTrue(f500.message.contains("500"))
        val f429 = footer(all.getValue("SCENE-429")).outcome as TurnOutcome.Failed
        assertEquals("rate_limited", f429.errorClass)
    }

    @Test
    fun cancelledScene() {
        val items = all.getValue("SCENE-SLOW")
        assertEquals(TurnOutcome.Cancelled, footer(items).outcome)
        assertTrue(items.any { it is ChatItem.Answer })
    }

    @Test
    fun longAnswerIsSplitIntoBlocks() {
        val items = all.getValue("SCENE-LONG")
        val blocks = items.filterIsInstance<ChatItem.Answer>().map { it.block }
        assertEquals(7, blocks.count { it is MdBlock.Heading })
        assertEquals(6, blocks.count { it is MdBlock.Code })
        assertEquals(6, blocks.count { it is MdBlock.Table })
        assertEquals(6, blocks.count { it is MdBlock.Quote })
        assertEquals(6, blocks.count { it is MdBlock.Rule })
        assertEquals(12, blocks.count { it is MdBlock.ListBlock })
        // 键不重。
        assertEquals(items.size, items.map { it.key }.toSet().size)
    }

    @Test
    fun everySceneWasRecorded() {
        assertEquals(
            listOf("SCENE-TOOLS", "SCENE-DANGER", "SCENE-FAIL", "SCENE-THINK", "SCENE-ASK", "SCENE-500", "SCENE-429",
                "SCENE-SLOW", "SCENE-LONG"),
            all.keys.toList(),
        )
    }
}
