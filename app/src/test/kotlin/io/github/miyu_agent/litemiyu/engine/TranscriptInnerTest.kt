package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.acp.SessionUpdate
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 经命令调的工具（`"$LITEMIYU_BIN" tool <名>`）的卡片（核心 027f0ceb，docs/01「LiteMiyu 3 的工具」）：编号是外层 `shell` 那一步的编号加 `.i<n>`，
 * 挂到外层那一步下面（[Step.inner]，同终端 `transcript/inner.rs`），不另起一步。现场和载入（重放）走同一条路、得到同一个样子。
 * 报文的形状照核心 `cli/acp/wire.rs` 的 `tool_call`、`tool_done`。
 */
class TranscriptInnerTest {
    private val clock = { 1_000L }

    private fun Transcript.feed(json: String) = Updates.apply(SessionUpdate.parse(JSONObject(json)), this, true, {}, clock)

    private val command = "ls 📁; \"\$LITEMIYU_BIN\" tool apply_patch <<'EOF'\n*** Begin Patch\n*** Add File: a.txt\n+你好🙂\n*** End Patch\nEOF\n\"\$LITEMIYU_BIN\" tool agent 查一下🔍 --description 查测试🧪"

    private val outer = """{"sessionUpdate":"tool_call","toolCallId":"3/call_1","title":"探路🧭","name":"shell","kind":"execute","status":"in_progress","rawInput":{"command":${JSONObject.quote(command)},"description":"探路🧭"}}"""
    private val patch = """{"sessionUpdate":"tool_call","toolCallId":"3/call_1.i1","title":"应用补丁","name":"apply_patch","kind":"edit","status":"in_progress","rawInput":{"patch":"*** Begin Patch\n*** Add File: a.txt\n+你好🙂\n*** End Patch"},"locations":[{"path":"/w/a.txt"}],"content":[{"type":"diff","path":"/w/a.txt","oldText":null,"newText":"你好🙂\n"}]}"""
    private val patchDone = """{"sessionUpdate":"tool_call_update","toolCallId":"3/call_1.i1","status":"completed"}"""
    private val agent = """{"sessionUpdate":"tool_call","toolCallId":"3/call_1.i2","title":"子代理","name":"subagent","kind":"other","status":"in_progress","rawInput":{"prompt":"查一下🔍","description":"查测试🧪"}}"""
    private val agentDone = """{"sessionUpdate":"tool_call_update","toolCallId":"3/call_1.i2","status":"completed","content":[{"type":"content","content":{"type":"text","text":"已派出：j1"}}]}"""
    private val outerDone = """{"sessionUpdate":"tool_call_update","toolCallId":"3/call_1","status":"completed","content":[{"type":"content","content":{"type":"text","text":"a.txt\n已派出：j1"}}]}"""

    private fun run(t: Transcript): ChatItem.Steps {
        for (j in listOf(outer, patch, patchDone, agent, agentDone, outerDone)) t.feed(j)
        t.feed("""{"sessionUpdate":"agent_message_chunk","content":{"type":"text","text":"做好了✅"}}""")
        t.finishTurn(TurnOutcome.Done, "m1")
        return t.snapshot().filterIsInstance<ChatItem.Steps>().single()
    }

    @Test
    fun innerCardsHangUnderTheirShellStep() {
        val t = Transcript(clock)
        t.userMessage("改个文件、派个子代理🙂", live = true)
        val seg = run(t)
        val shell = seg.steps.single()
        assertEquals("3/call_1", shell.id)
        assertEquals(StepStatus.DONE, shell.status)
        assertEquals(listOf("3/call_1.i1", "3/call_1.i2"), shell.inner.map { it.id })
        val (edit, sub) = shell.inner
        assertEquals(StepKind.EDIT, edit.kind)
        assertEquals("apply_patch", edit.tool)
        assertEquals(StepStatus.DONE, edit.status)
        // 补丁做成了的不带内容：开头报的对比留着
        assertEquals(1, edit.diffs.single().added)
        assertEquals("/w/a.txt", edit.path)
        assertEquals("subagent", sub.tool)
        assertEquals("已派出：j1", sub.text)
        assertTrue("派子代理的那一步点了去后台面板", sub.background)
    }

    @Test
    fun aLoadedSessionGivesTheSameSteps() {
        val live = Transcript(clock)
        live.userMessage("改个文件、派个子代理🙂", live = true)
        val a = run(live).steps.single()
        val loaded = Transcript(clock)
        loaded.userMessage("改个文件、派个子代理🙂")
        val b = run(loaded).steps.single()
        assertEquals(a.inner.map { listOf(it.id, it.tool, it.kind, it.status, it.text, it.diffs, it.path) },
            b.inner.map { listOf(it.id, it.tool, it.kind, it.status, it.text, it.diffs, it.path) })
        assertTrue("载入的不写用时", b.inner.none { it.timed })
    }

    @Test
    fun theSummaryCountsFilesChangedThroughTheCommand() {
        val t = Transcript(clock)
        t.userMessage("改个文件🙂", live = true)
        val tally = Tally.of(run(t).steps, 2_000L)
        // 同终端 `Tally::count_at`：外层是一条命令；经命令改的文件算编辑、接加减的行数；别的内层调用不另数
        assertEquals(1, tally.commands)
        assertEquals(1, tally.edits)
        assertEquals(1, tally.added)
        assertEquals(0, tally.tools)
        assertEquals(0, tally.agents)
        assertEquals("一段里只有一条命令：写它的短标题", "探路🧭", tally.commandTitle)
    }

    @Test
    fun anInnerCardWhoseShellStepIsUnknownStandsAlone() {
        // 外层那一步不在手里（分段载入切在中间等）：照一步画，不丢
        val t = Transcript(clock)
        t.userMessage("只有内层🙂")
        t.feed(patch)
        t.feed(patchDone)
        val seg = t.snapshot().filterIsInstance<ChatItem.Steps>().single()
        assertEquals(listOf("3/call_1.i1"), seg.steps.map { it.id })
    }

    @Test
    fun aRunningInnerCallFailsWhenTheCoreGoesAway() {
        val t = Transcript(clock)
        t.userMessage("跑着🙂", live = true)
        t.feed(outer)
        t.feed(agent)
        t.abandonRunning()
        val shell = t.snapshot().filterIsInstance<ChatItem.Steps>().single().steps.single()
        assertEquals(StepStatus.FAILED, shell.status)
        assertEquals(StepStatus.FAILED, shell.inner.single().status)
    }

    @Test
    fun anAgentStartedThroughTheCommandPairsWithItsJob() {
        val t = Transcript(clock)
        t.userMessage("派个子代理🙂", live = true)
        val steps = run(t).steps
        val job = io.github.miyu_agent.litemiyu.acp.Job("j1", io.github.miyu_agent.litemiyu.acp.JobKind.AGENT, "查测试🧪", null,
            io.github.miyu_agent.litemiyu.acp.JobState.RUNNING, null, null, null, 1_000L, null, 0, "")
        assertEquals("j1", JobLink.of(steps, listOf(job))["3/call_1.i2"])
    }

    @Test
    fun liveInnerCardsFindAShellStepThatWasPrepared() {
        // 实测（h154 runs/t1-a，核心 027f0ce）：现场的外层那一步先报「准备」，编号是准备时的（3/~2.0），一直用它；内层卡片的编号照真的
        // 调用编号写（3/call_2.i1）。载入时外层是 3/call_2，对得上；现场照同一行里在跑的那条命令认
        val t = Transcript(clock)
        t.userMessage("写个文件🙂", live = true)
        t.feed("""{"sessionUpdate":"tool_call","toolCallId":"1/~1.0","title":"准备执行命令","name":"shell","kind":"execute","status":"pending","_meta":{"litemiyu":{"preparing":true}}}""")
        t.feed("""{"sessionUpdate":"tool_call_update","toolCallId":"1/~1.0","status":"completed","content":[{"type":"content","content":{"type":"text","text":"x"}}],"_meta":{"litemiyu":{"preparing":false}}}""")
        t.feed("""{"sessionUpdate":"tool_call","toolCallId":"3/~2.0","title":"准备执行命令","name":"shell","kind":"execute","status":"pending","_meta":{"litemiyu":{"preparing":true}}}""")
        t.feed("""{"sessionUpdate":"tool_call_update","toolCallId":"3/~2.0","title":"写个文件","status":"in_progress","rawInput":{"command":${JSONObject.quote(command)},"description":"写个文件"},"_meta":{"litemiyu":{"preparing":false}}}""")
        t.feed(patch.replace("3/call_1.i1", "3/call_2.i1"))
        t.feed(patchDone.replace("3/call_1.i1", "3/call_2.i1"))
        t.feed("""{"sessionUpdate":"tool_call_update","toolCallId":"3/~2.0","status":"completed","content":[{"type":"content","content":{"type":"text","text":"Done."}}]}""")
        val steps = t.snapshot().filterIsInstance<ChatItem.Steps>().single().steps
        assertEquals(listOf("1/~1.0", "3/~2.0"), steps.map { it.id })
        assertEquals(listOf("3/call_2.i1"), steps[1].inner.map { it.id })
        assertEquals(StepStatus.DONE, steps[1].inner.single().status)
        assertTrue(steps[0].inner.isEmpty())
    }

    private fun prepared(id: String) = """{"sessionUpdate":"tool_call","toolCallId":"$id","title":"准备执行命令","name":"shell","kind":"execute","status":"pending","_meta":{"litemiyu":{"preparing":true}}}"""
    private fun started(id: String, title: String) = """{"sessionUpdate":"tool_call_update","toolCallId":"$id","title":"$title","status":"in_progress","rawInput":{"command":${JSONObject.quote(command)},"description":"$title"},"_meta":{"litemiyu":{"preparing":false}}}"""
    private fun finished(id: String) = """{"sessionUpdate":"tool_call_update","toolCallId":"$id","status":"completed","content":[{"type":"content","content":{"type":"text","text":"Done."}}]}"""

    /** 核心 AD-108 起的现场：一步里两条并行、都准备过的命令，内层卡片的编号前半段是各自外层准备时的编号，交错着来。 */
    private fun parallel(t: Transcript) {
        t.feed(prepared("3/~2.0"))
        t.feed(prepared("3/~2.1"))
        t.feed(started("3/~2.0", "改文件📝"))
        t.feed(started("3/~2.1", "派子代理🔍"))
        t.feed(patch.replace("3/call_1.i1", "3/~2.0.i1"))
        t.feed(agent.replace("3/call_1.i2", "3/~2.1.i2"))
        t.feed(agentDone.replace("3/call_1.i2", "3/~2.1.i2"))
        t.feed(patchDone.replace("3/call_1.i1", "3/~2.0.i1"))
    }

    @Test
    fun parallelCommandsKeepTheirOwnInnerCards() {
        // 核心 AD-108：内层卡片编号的前半段同应用看到的外层卡片，照编号挂；两条在跑的命令各挂各的
        val t = Transcript(clock)
        t.userMessage("两件一起做🙂", live = true)
        parallel(t)
        t.feed(finished("3/~2.1"))
        t.feed(finished("3/~2.0"))
        val steps = t.snapshot().filterIsInstance<ChatItem.Steps>().single().steps
        assertEquals(listOf("3/~2.0", "3/~2.1"), steps.map { it.id })
        assertEquals(listOf("3/~2.0.i1"), steps[0].inner.map { it.id })
        assertEquals("apply_patch", steps[0].inner.single().tool)
        assertEquals(listOf("3/~2.1.i2"), steps[1].inner.map { it.id })
        assertEquals("subagent", steps[1].inner.single().tool)
        assertTrue(steps.flatMap { it.inner }.all { it.status == StepStatus.DONE })
    }

    @Test
    fun withIdsFromTheCoreAnInnerCardIsNotGuessedOntoARunningCommand() {
        // 核心照外层准备时的编号写内层（见过 `/~` 的内层编号）以后，前半段不在手里的（后台命令里调的，编号接的是那时的行）不再照
        // 「同一行在跑的命令」猜，照一步画
        val t = Transcript(clock)
        t.userMessage("两件一起做🙂", live = true)
        parallel(t)
        t.feed(patch.replace("3/call_1.i1", "3/call_9.i3"))
        val steps = t.snapshot().filterIsInstance<ChatItem.Steps>().single().steps
        assertEquals(listOf("3/~2.0", "3/~2.1", "3/call_9.i3"), steps.map { it.id })
        assertEquals(listOf("3/~2.1.i2"), steps[1].inner.map { it.id })
    }
}
