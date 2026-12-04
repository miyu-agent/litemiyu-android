package io.github.miyu_agent.litemiyu.linux

import io.github.miyu_agent.litemiyu.linux.TaskAction.CANCEL
import io.github.miyu_agent.litemiyu.linux.TaskAction.DISMISS
import io.github.miyu_agent.litemiyu.linux.TaskAction.OTHER
import io.github.miyu_agent.litemiyu.linux.TaskAction.RESUME
import io.github.miyu_agent.litemiyu.linux.TaskAction.RETRY
import io.github.miyu_agent.litemiyu.linux.TaskAction.SETUP_TOOLS
import io.github.miyu_agent.litemiyu.linux.TaskAction.SKIP
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 装的卡片上给哪几个按钮（项目主人：下载失败的话要给重试和跳过）。 */
class TaskActionsTest {
    private fun failed(kind: FailureKind, stage: TaskPhase = TaskPhase.DOWNLOAD, done: Long = 0, total: Long = 0) =
        LinuxTask("ubuntu", withTools = true, phase = TaskPhase.FAILED, done = done, total = total, failure = TaskFailure(install = kind, stage = stage))

    private fun tools(kind: ToolsFailure) = LinuxTask("debian", withTools = true, phase = TaskPhase.DONE, failure = TaskFailure(tools = kind, stage = TaskPhase.TOOLS))

    @Test
    fun runningOffersCancelAndWhenStalledRetryWithSkipInOnboarding() {
        for (phase in listOf(TaskPhase.WAITING, TaskPhase.DOWNLOAD, TaskPhase.UNPACK, TaskPhase.TOOLS)) {
            val t = LinuxTask("ubuntu", withTools = true, phase = phase)
            assertEquals(listOf(CANCEL), TaskActions.of(t, onboarding = true, stalled = false))
            assertEquals(listOf(CANCEL), TaskActions.of(t, onboarding = false, stalled = false))
        }
        val t = LinuxTask("ubuntu", withTools = true, phase = TaskPhase.DOWNLOAD)
        assertEquals(listOf(SKIP, RETRY), TaskActions.of(t, onboarding = true, stalled = true))
        assertEquals(listOf(CANCEL, RETRY), TaskActions.of(t, onboarding = false, stalled = true))
    }

    @Test
    fun everyFailureInOnboardingHasSkipAndRetryWhenRetryMakesSense() {
        for (kind in FailureKind.entries) {
            val a = TaskActions.of(failed(kind), onboarding = true, stalled = false)
            // 引导里任何一种没成都能往下走、能回清单换一个
            assertTrue("$kind: $a", SKIP in a && OTHER in a)
            val again = when (kind) {
                FailureKind.UNAVAILABLE, FailureKind.UNSUPPORTED_FORMAT -> null
                FailureKind.CANCELLED -> RESUME
                else -> RETRY
            }
            if (again == null) assertEquals(listOf(OTHER, SKIP), a) else assertEquals(listOf(OTHER, SKIP, again), a)
            // 设置里：「关闭」和重来，不会只剩一个「关闭」（重来不了的除外）
            val s = TaskActions.of(failed(kind), onboarding = false, stalled = false)
            assertEquals(listOfNotNull(DISMISS, again), s)
        }
    }

    @Test
    fun pythonAndGitFailuresOfferToInstallJustThem() {
        for (kind in listOf(ToolsFailure.NETWORK, ToolsFailure.NO_SPACE, ToolsFailure.FAILED, ToolsFailure.CANCELLED)) {
            assertEquals(listOf(SKIP, SETUP_TOOLS), TaskActions.of(tools(kind), onboarding = true, stalled = false))
            assertEquals(listOf(DISMISS, SETUP_TOOLS), TaskActions.of(tools(kind), onboarding = false, stalled = false))
        }
        // 这个发行版的 Python 要自己装：不是没成，引导里页底照常「下一步」
        assertEquals(emptyList<TaskAction>(), TaskActions.of(tools(ToolsFailure.UNSUPPORTED), onboarding = true, stalled = false))
        assertEquals(listOf(DISMISS), TaskActions.of(tools(ToolsFailure.UNSUPPORTED), onboarding = false, stalled = false))
    }

    @Test
    fun doneOffersNothingInOnboardingAndCloseInSettings() {
        val t = LinuxTask("alpine", withTools = false, phase = TaskPhase.DONE)
        assertEquals(emptyList<TaskAction>(), TaskActions.of(t, onboarding = true, stalled = false))
        assertEquals(listOf(DISMISS), TaskActions.of(t, onboarding = false, stalled = false))
    }

    @Test
    fun keptBytesOnlyWhenTheDownloadStoppedHalfway() {
        assertEquals(11L to 33L, TaskActions.kept(failed(FailureKind.NETWORK, done = 11, total = 33)))
        assertEquals(11L to 33L, TaskActions.kept(failed(FailureKind.CANCELLED, done = 11, total = 33)))
        assertEquals(11L to 33L, TaskActions.kept(failed(FailureKind.NO_SPACE, done = 11, total = 33)))
        // 校验不对的已经删了；没下到字节的不说；解包时停下的包已经下全了
        assertNull(TaskActions.kept(failed(FailureKind.CHECKSUM, done = 33, total = 33)))
        assertNull(TaskActions.kept(failed(FailureKind.NETWORK, done = 0, total = 33)))
        assertNull(TaskActions.kept(failed(FailureKind.NO_SPACE, stage = TaskPhase.UNPACK, done = 5, total = 90)))
        assertNull(TaskActions.kept(tools(ToolsFailure.NETWORK)))
    }
}
