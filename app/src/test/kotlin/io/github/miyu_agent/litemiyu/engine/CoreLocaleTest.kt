package io.github.miyu_agent.litemiyu.engine

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Locale

/** 核心照 LANG 认语言（zh 开头是中文）：定下来的界面语言是简体时给简体的写法，别的给英文的（docs/04-多语言.md）。 */
class CoreLocaleTest {
    @Test
    fun chineseGetsAChineseLangAndEverythingElseEnglish() {
        assertEquals(mapOf("LANG" to "zh_CN.UTF-8"), CoreLocale.environment(Locale.SIMPLIFIED_CHINESE))
        assertEquals("zh_CN.UTF-8", CoreLocale.lang(Locale.forLanguageTag("zh")))
        // 繁体：现在的核心没有繁体，给英文（原来给 zh_TW，核心认成中文说简体，界面是英文：用户报的半英半中）
        assertEquals("en_US.UTF-8", CoreLocale.lang(Locale.forLanguageTag("zh-TW")))
        assertEquals("en_US.UTF-8", CoreLocale.lang(Locale.forLanguageTag("zh-HK")))
        assertEquals("zh_CN.UTF-8", CoreLocale.lang(Locale.forLanguageTag("zh-SG")))
        assertEquals("zh_CN.UTF-8", CoreLocale.lang(Locale.forLanguageTag("zh-Hans-CN")))
        assertEquals("en_US.UTF-8", CoreLocale.lang(Locale.US))
        assertEquals("en_US.UTF-8", CoreLocale.lang(Locale.GERMANY))
        assertEquals("en_US.UTF-8", CoreLocale.lang(Locale.ROOT))
    }

    @Test
    fun theLangComesFromTheTagDecidedForTheInterface() {
        assertEquals(mapOf("LANG" to "zh_CN.UTF-8"), CoreLocale.environment("zh-Hans"))
        assertEquals("zh_CN.UTF-8", CoreLocale.launched)
        assertEquals(mapOf("LANG" to "en_US.UTF-8"), CoreLocale.environment("en"))
        assertEquals("en_US.UTF-8", CoreLocale.launched)
        // 表里没有的标签给英文
        assertEquals("en_US.UTF-8", CoreLocale.lang("ja"))
    }
}
