package io.github.miyu_agent.litemiyu.ui.chat

import io.github.miyu_agent.litemiyu.engine.StepStatus
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 思考的全文能不能长按选字（SEL-1：原来思考的字怎么都选不了，长按还算成点、把思考收起）。 */
class ThoughtSelectTest {
    @Test
    fun finishedThoughtIsSelectable() {
        assertTrue(thoughtSelectable(StepStatus.DONE))
        // 中断、出错收掉的那一段思考同样能选
        assertTrue(thoughtSelectable(StepStatus.FAILED))
    }

    @Test
    fun thinkingNowIsNotSelectable() {
        // 字还在变：Compose 的选区在字变了时会清掉，不包
        assertFalse(thoughtSelectable(StepStatus.RUNNING))
        assertFalse(thoughtSelectable(StepStatus.PENDING))
    }
}
