package io.github.miyu_agent.litemiyu.engine

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 一句话都没说过的会话（[OpenSession.untouched]）：换工作目录、离开时当空会话删掉都照它。 */
class UntouchedTest {
    @Test
    fun aNewSessionIsUntouched() {
        assertTrue(OpenSession(status = SessionStatus.Open).untouched(empty = true))
    }

    @Test
    fun undoneToEmptyIsNotUntouched() {
        // 说过话、撤光了：正文空，可会话有日志、能恢复，不能当新的换工作目录（h48 记的：原来界面照「列表空」又让换）
        assertFalse(OpenSession(status = SessionStatus.Open, spoke = true).untouched(empty = true))
        // 载入的、撤光了的旧会话：有标题的也不算
        assertFalse(OpenSession(status = SessionStatus.Open, title = "整理下载目录🗂️").untouched(empty = true))
    }

    @Test
    fun anythingInTheListIsNotUntouched() {
        assertFalse(OpenSession(status = SessionStatus.Open).untouched(empty = false))
    }
}
