package io.github.miyu_agent.litemiyu.platform

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 「该不该问通知的权限」「该不该发通知」的判断。 */
class NoticeRulesTest {
    @Test
    fun askForTheNotificationPermissionOnlyOnceWhenATurnStartsOnAndroid13AndLater() {
        assertTrue(NoticeRules.shouldAsk(sdk = 33, granted = false, asked = false, running = true))
        assertTrue(NoticeRules.shouldAsk(sdk = 37, granted = false, asked = false, running = true))
        assertFalse(NoticeRules.shouldAsk(sdk = 32, granted = false, asked = false, running = true))
        assertFalse(NoticeRules.shouldAsk(sdk = 37, granted = true, asked = false, running = true))
        assertFalse(NoticeRules.shouldAsk(sdk = 37, granted = false, asked = true, running = true))
        assertFalse(NoticeRules.shouldAsk(sdk = 37, granted = false, asked = false, running = false))
    }
}
