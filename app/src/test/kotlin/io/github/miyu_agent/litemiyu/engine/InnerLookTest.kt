package io.github.miyu_agent.litemiyu.engine

import org.junit.Assert.assertEquals
import org.junit.Test

/** 外层 `shell` 那一步画成哪种样子（[InnerLook]，同终端 `ui/timeline/inner.rs` 的 `look`）。 */
class InnerLookTest {
    private fun shell(command: String, status: StepStatus = StepStatus.DONE, inner: List<Step> = emptyList(), background: Boolean = false) =
        Step("1/call_1", StepKind.COMMAND, "shell", "", command, "短标题🙂", null, status, "", emptyList(), null, 0, if (status == StepStatus.RUNNING) null else 5,
            background = background, inner = inner)

    private fun inner(n: Int, tool: String = "history", status: StepStatus = StepStatus.DONE) =
        Step("1/call_1.i$n", Steps.kindOf(tool, null), tool, "", null, null, null, status, "结果🙂", emptyList(), null, 1, 2)

    private val two = "\"\$LITEMIYU_BIN\" tool history 补丁; echo ==; \"\$LITEMIYU_BIN\" tool jobs"

    @Test
    fun onlyCallsWithEveryCallRecordedLooksLikeNativeSteps() {
        assertEquals(InnerLook.CALLS, InnerLook.of(shell(two, inner = listOf(inner(1), inner(2, "jobs")))))
        // 还在跑：记下的不多于命令里调的
        assertEquals(InnerLook.CALLS, InnerLook.of(shell(two, StepStatus.RUNNING, listOf(inner(1)))))
    }

    @Test
    fun aMissingCallOrAnotherFailureOrBackgroundIsMixed() {
        // 少了一次（项目里的工具、参数写错了）：输出只在命令的输出里
        assertEquals(InnerLook.MIXED, InnerLook.of(shell(two, inner = listOf(inner(1)))))
        // 外层出错、内层都没出错：出错的是别处
        assertEquals(InnerLook.MIXED, InnerLook.of(shell(two, StepStatus.FAILED, listOf(inner(1), inner(2, "jobs")))))
        assertEquals(InnerLook.CALLS, InnerLook.of(shell(two, StepStatus.FAILED, listOf(inner(1), inner(2, "jobs", StepStatus.FAILED)))))
        assertEquals(InnerLook.MIXED, InnerLook.of(shell(two, inner = listOf(inner(1), inner(2, "jobs")), background = true)))
        assertEquals(InnerLook.MIXED, InnerLook.of(shell("ls; \"\$LITEMIYU_BIN\" tool history", inner = listOf(inner(1)))))
    }

    @Test
    fun noInnerCallsIsPlain() {
        assertEquals(InnerLook.PLAIN, InnerLook.of(shell("ls -la 📁")))
        // 还在跑、命令里有调用、还没报内层：照混着的画（终端同）
        assertEquals(InnerLook.MIXED, InnerLook.of(shell("ls; litemiyu tool history", StepStatus.RUNNING)))
        assertEquals(InnerLook.PLAIN, InnerLook.of(inner(1)))
    }
}
