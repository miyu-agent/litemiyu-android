package io.github.miyu_agent.litemiyu.platform

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 应用的语言写给核心的 `ui.language`（[LanguageRule]）。 */
class LanguageRuleTest {
    @Test
    fun appLanguageToCoreValue() {
        assertEquals("auto", LanguageRule.coreValue(null))
        assertEquals("auto", LanguageRule.coreValue(""))
        assertEquals("zh", LanguageRule.coreValue("zh-CN"))
        assertEquals("zh", LanguageRule.coreValue("zh-Hans-CN,en-US"))
        assertEquals("zh", LanguageRule.coreValue("zh"))
        assertEquals("en", LanguageRule.coreValue("en"))
        assertEquals("en", LanguageRule.coreValue("en-GB,zh-CN"))
        // 应用只有英文和简体中文：选了日文时应用显示英文，核心也说英文。
        assertEquals("en", LanguageRule.coreValue("ja-JP"))
        // 不是「zh」打头的别的语言不算中文。
        assertEquals("en", LanguageRule.coreValue("zu"))
    }

    @Test
    fun writeOnlyWhenDifferent() {
        // 系统设置里给应用选了英文，核心还是中文（实测见到的「英文界面里夹着中文」）：要写。
        assertTrue(LanguageRule.needsWrite("zh", "auto", "en"))
        // 核心没写过（是默认的跟随系统），应用也跟随系统：不写。
        assertFalse(LanguageRule.needsWrite(null, "auto", "auto"))
        assertFalse(LanguageRule.needsWrite(null, null, "auto"))
        assertTrue(LanguageRule.needsWrite(null, "auto", "zh"))
        assertFalse(LanguageRule.needsWrite("en", "auto", "en"))
        // 应用改回跟随系统、核心还是写死的中文：写回 auto。
        assertTrue(LanguageRule.needsWrite("zh", "auto", "auto"))
    }
}
