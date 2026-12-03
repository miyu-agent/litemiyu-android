package io.github.miyu_agent.litemiyu.ui.sheets

import io.github.miyu_agent.litemiyu.engine.ChatItem
import io.github.miyu_agent.litemiyu.engine.DiffKind
import io.github.miyu_agent.litemiyu.engine.DiffLine
import io.github.miyu_agent.litemiyu.engine.FileDiff
import io.github.miyu_agent.litemiyu.engine.Step
import io.github.miyu_agent.litemiyu.engine.StepKind
import io.github.miyu_agent.litemiyu.engine.StepStatus
import org.junit.Assert.assertEquals
import org.junit.Test

/** 文件修改页（[FileDiffPage]）收哪几次改动：同一文件的几次接在一起、从早到晚，没做成的不算。 */
class FileChangesTest {
    private fun edit(id: String, path: String, line: String, status: StepStatus = StepStatus.DONE) =
        Step(id, StepKind.EDIT, "edit", "编辑 $path", null, null, path, status, "", listOf(FileDiff(path, listOf(DiffLine(DiffKind.ADDED, line)), 1, 0)), null, 0L, 1L)

    @Test
    fun sameFileAcrossTurnsInOrder() {
        val p = "/storage/emulated/0/LiteMiyu/笔记🙂/notes.md"
        val items = listOf(
            ChatItem.Steps("s1", listOf(edit("a", p, "第一次"), edit("b", "/w/other.txt", "别的")), live = false),
            ChatItem.User("u", "再改", 0),
            ChatItem.Steps("s2", listOf(edit("c", p, "没成", StepStatus.FAILED), edit("d", p, "第二次")), live = false),
        )
        assertEquals(listOf("a", "d"), changesOf(items, p).map { it.first.id })
        assertEquals("第二次", changesOf(items, p)[1].second.lines.single().text)
    }
}
