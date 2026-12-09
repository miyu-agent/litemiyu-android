package io.github.miyu_agent.litemiyu.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 核心回「消息未发送：<原因码>」时照码认出附件的问题。 */
class AttachProblemTest {
    @Test
    fun coreReasonCodesAreRecognised() {
        assertEquals(AttachProblem.TOO_BIG, AttachProblem.of("消息未发送：attachment_too_big", null))
        assertEquals(AttachProblem.NOT_IMAGE, AttachProblem.of("not sent: attachment_not_image", null))
        assertEquals(AttachProblem.UNREADABLE, AttachProblem.of("消息未发送：attachment_unreadable\n", null))
        assertEquals(AttachProblem.UNREADABLE, AttachProblem.of("/x/附件/图.jpg (No such file)", Engine.ATTACHMENT_UNREADABLE))
    }

    @Test
    fun otherErrorsAreLeftAlone() {
        assertNull(AttachProblem.of("rate limited 🙂", "rate_limited"))
        assertNull(AttachProblem.of("attachment_too_big happened earlier, now something else", null))
        // 主线 PX-1 起核心不再缩图，这个码不会再有（旧核心才回）：不认，照别的出错写核心的原话
        assertNull(AttachProblem.of("消息未发送：attachment_unshrinkable", null))
    }
}
