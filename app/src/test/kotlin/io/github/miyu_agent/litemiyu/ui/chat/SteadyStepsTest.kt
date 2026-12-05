package io.github.miyu_agent.litemiyu.ui.chat

import io.github.miyu_agent.litemiyu.engine.ChatItem
import io.github.miyu_agent.litemiyu.engine.Step
import io.github.miyu_agent.litemiyu.engine.StepKind
import io.github.miyu_agent.litemiyu.engine.StepStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class SteadyStepsTest {
    private fun think(id: String, text: String, end: Long? = null) =
        Step(id, StepKind.THOUGHT, null, "", null, null, null, if (end == null) StepStatus.RUNNING else StepStatus.DONE, text, emptyList(), null, 0, end)

    private fun cmd(id: String, out: String = "", end: Long? = 500) =
        Step(id, StepKind.COMMAND, "shell", "Run ls", "ls -la", "列出目录📂", null, if (end == null) StepStatus.RUNNING else StepStatus.DONE, out, emptyList(), null, 0, end)

    private fun seg(vararg s: Step) = ChatItem.Steps("seg-1", s.toList(), live = true, turnRunning = true)

    @Test
    fun onlyTheThoughtGrowingKeepsTheSameObject() {
        val steady = SteadySteps()
        val a = seg(cmd("c1", "第一行🙂\n"), think("t1", "先想一想🤔"))
        assertSame(a, steady.of(a))
        val b = seg(cmd("c1", "第一行🙂\n"), think("t1", "先想一想🤔：要读哪些文件"))
        assertSame(a, steady.of(b))
        val c = seg(cmd("c1", "第一行🙂\n"), think("t1", "先想一想🤔：要读哪些文件、改哪几处 and why"))
        assertSame(a, steady.of(c))
        // 窥视、全文拿的是最新的字
        assertEquals(GrowingThought("t1", "先想一想🤔：要读哪些文件、改哪几处 and why"), SteadySteps.growing(c))
    }

    @Test
    fun otherChangesGiveTheNewObject() {
        val steady = SteadySteps()
        val a = seg(think("t1", "先想一想🤔"))
        steady.of(a)
        // 想完了
        val done = seg(think("t1", "先想一想🤔", end = 900))
        assertSame(done, steady.of(done))
        // 新来一步
        val more = seg(think("t1", "先想一想🤔", end = 900), cmd("c1", end = null))
        assertSame(more, steady.of(more))
        // 命令的输出变了也算
        val out = seg(think("t1", "先想一想🤔", end = 900), cmd("c1", "输出📄", end = null))
        assertSame(out, steady.of(out))
        assertNull(SteadySteps.growing(out))
    }

    @Test
    fun fromNoWordsToSomeIsAChange() {
        // 没有字时那一行点不开、没有窥视；有了字以后要能点：这一下要交新的
        val steady = SteadySteps()
        val a = seg(think("t1", ""))
        steady.of(a)
        val b = seg(think("t1", "好🙂"))
        assertNotSame(a, steady.of(b))
        assertSame(b, steady.of(b))
    }

    @Test
    fun aThoughtThatIsDoneDoesNotHideItsTextChange() {
        // 做完的思考的字变了（重放补齐之类）不算「只是在长」
        val a = seg(think("t1", "想过了", end = 800), think("t2", "还在想"))
        val b = seg(think("t1", "想过了，又补了一句✅", end = 800), think("t2", "还在想"))
        assertEquals(false, SteadySteps.onlyThoughtGrew(a, b))
        assertEquals(GrowingThought("t2", "还在想"), SteadySteps.growing(b))
    }
}
