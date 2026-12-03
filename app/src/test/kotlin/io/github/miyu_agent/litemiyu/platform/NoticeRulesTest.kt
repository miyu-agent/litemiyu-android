package io.github.miyu_agent.litemiyu.platform

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 「该不该问通知的权限」「该不该发通知」的判断。 */
class NoticeRulesTest {
    @Test
    fun askForTheNotificationPermissionOnlyOnceAfterATurnEndsOnAndroid13AndLater() {
        assertTrue(NoticeRules.shouldAsk(sdk = 33, granted = false, asked = false, turnEnded = true))
        assertTrue(NoticeRules.shouldAsk(sdk = 37, granted = false, asked = false, turnEnded = true))
        assertFalse(NoticeRules.shouldAsk(sdk = 32, granted = false, asked = false, turnEnded = true))
        assertFalse(NoticeRules.shouldAsk(sdk = 37, granted = true, asked = false, turnEnded = true))
        assertFalse(NoticeRules.shouldAsk(sdk = 37, granted = false, asked = true, turnEnded = true))
        // 一轮还在跑（或者一轮都还没做完）时不问
        assertFalse(NoticeRules.shouldAsk(sdk = 37, granted = false, asked = false, turnEnded = false))
    }
}
