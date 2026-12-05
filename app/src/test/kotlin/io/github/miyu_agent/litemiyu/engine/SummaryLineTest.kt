package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.engine.SummaryLine.Cell
import io.github.miyu_agent.litemiyu.engine.SummaryLine.Kind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 一段收起那一行（照终端 summary.rs）：打头的是哪一格、后面接什么、什么时候整行红。 */
class SummaryLineTest {
    private var n = 0
    private fun step(kind: StepKind, tool: String?, status: StepStatus = StepStatus.DONE, description: String? = null,
                     diffs: List<FileDiff> = emptyList(), start: Long = 0, end: Long? = 1000) =
        Step("s${n++}", kind, tool, "", null, description, null, status, "", diffs, null, start, end)

    private fun kinds(line: SummaryLine) = line.cells.map { it.kind }

    @Test
    fun onlyThoughtsSayHowLongItThought() {
        val line = SummaryLine.of(listOf(step(StepKind.THOUGHT, null, start = 0, end = 1200)), 5000)
        assertEquals(listOf(Cell(Kind.THOUGHT_FOR, ms = 1200)), line.cells)
        assertFalse(line.failed)
    }

    @Test
    fun replayedStepsSayNoTimes() {
        // 载入的历史（Step.timed = false）：只想过的写「思考」不写秒数；有工具的不写用时那一格，别的照旧（中文的短标题、表情不受影响）。
        val thought = step(StepKind.THOUGHT, null, start = 0, end = 1).copy(timed = false)
        assertEquals(listOf(Cell(Kind.THOUGHT)), SummaryLine.of(listOf(thought), 5000).cells)
        val steps = listOf(thought, step(StepKind.COMMAND, "shell", StepStatus.FAILED, description = "看看目录 🙂", end = 1).copy(timed = false))
        val line = SummaryLine.of(steps, 5000)
        assertEquals(listOf(Kind.TITLE, Kind.THOUGHTS, Kind.ERRORS), kinds(line))
        assertEquals("看看目录 🙂", line.cells[0].text)
        assertTrue(line.failed)
    }

    @Test
    fun countsEachKindAfterTheLead() {
        val diff = FileDiff("/w/a.md", emptyList(), 273, 0)
        val steps = listOf(
            step(StepKind.THOUGHT, null, start = 0),
            step(StepKind.COMMAND, "shell", description = "看看"), step(StepKind.COMMAND, "shell"),
            step(StepKind.EDIT, "write", diffs = listOf(diff)),
            step(StepKind.READ, "read"), step(StepKind.OTHER, "history"),
            step(StepKind.COMMAND, "shell", StepStatus.FAILED, start = 100, end = 443_000),
        )
        val line = SummaryLine.of(steps, 0)
        assertEquals(listOf(Kind.RAN, Kind.EDITS, Kind.TOOLS, Kind.THOUGHTS, Kind.ERRORS, Kind.TOOK), kinds(line))
        assertEquals(3, line.cells[0].count)
        assertEquals(2, line.cells[2].count)
        assertEquals(273 to 0, line.added to line.removed)
        assertEquals(443_000L, line.cells.last().ms)
        assertFalse(line.failed)
    }

    @Test
    fun aLoneTitledCommandLeadsWithItsTitleAndGoesRedWhenItFails() {
        val ok = SummaryLine.of(listOf(step(StepKind.THOUGHT, null), step(StepKind.COMMAND, "shell", description = "打印 300 行 🙂")), 0)
        assertEquals(Cell(Kind.TITLE, text = "打印 300 行 🙂"), ok.cells[0])
        assertEquals(listOf(Kind.TITLE, Kind.THOUGHTS, Kind.TOOK), kinds(ok))
        val bad = SummaryLine.of(listOf(step(StepKind.COMMAND, "shell", StepStatus.FAILED, description = "跑测试")), 0)
        assertTrue(bad.failed)
        // 和别的工具同段时不整行红，出错那一格照旧红（界面上）。
        val mixed = SummaryLine.of(listOf(step(StepKind.COMMAND, "shell", StepStatus.FAILED, description = "跑测试"), step(StepKind.READ, "read")), 0)
        assertFalse(mixed.failed)
    }

    @Test
    fun editsAgentsAndMessagesLeadWhenThereAreNoCommands() {
        assertEquals(listOf(Kind.MADE, Kind.TOOK), kinds(SummaryLine.of(listOf(step(StepKind.EDIT, "edit")), 0)))
        assertEquals(listOf(Kind.SPAWNED, Kind.MESSAGES, Kind.TOOK),
            kinds(SummaryLine.of(listOf(step(StepKind.OTHER, "subagent"), step(StepKind.OTHER, "message_agent")), 0)))
        // 没改成的编辑算一件工具、一个错。
        assertEquals(listOf(Kind.USED, Kind.ERRORS, Kind.TOOK), kinds(SummaryLine.of(listOf(step(StepKind.EDIT, "edit", StepStatus.REFUSED)), 0)))
    }

    @Test
    fun onlyOneStepSpinsAtATime() {
        val thinking = step(StepKind.THOUGHT, null, StepStatus.RUNNING, end = null)
        assertEquals(1, activeStep(listOf(step(StepKind.COMMAND, "shell", StepStatus.RUNNING, end = null), thinking)))
        assertEquals(1, activeStep(listOf(step(StepKind.READ, "read"), step(StepKind.COMMAND, "shell", StepStatus.RUNNING, end = null),
            step(StepKind.COMMAND, "shell", StepStatus.RUNNING, end = null))))
        assertEquals(-1, activeStep(listOf(step(StepKind.READ, "read"))))
    }

    @Test
    fun aLiveSegmentSaysNoTimes() {
        // 进行中的一段点开时打头的那一行（项目主人 2026-12-05）：用时还在走，不写死；只想过的写「N 次思考」
        val thinking = step(StepKind.THOUGHT, null, StepStatus.RUNNING, start = 0, end = null)
        assertEquals(listOf(Cell(Kind.THOUGHTS, 1)), SummaryLine.of(listOf(thinking), 5000, live = true).cells)
        val steps = listOf(step(StepKind.THOUGHT, null, end = 300), step(StepKind.COMMAND, "shell", StepStatus.RUNNING, description = "跑一遍测试 🧪", end = null))
        val line = SummaryLine.of(steps, 5000, live = true)
        assertEquals(listOf(Kind.TITLE, Kind.THOUGHTS), kinds(line))
        assertEquals(listOf(Kind.TITLE, Kind.THOUGHTS, Kind.TOOK), kinds(SummaryLine.of(steps, 5000)))
    }
}
