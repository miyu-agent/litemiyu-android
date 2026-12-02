package io.github.miyu_agent.litemiyu.engine

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Locale

/** 核心照 LANG 认语言（zh 开头是中文）：应用的语言是中文时给中文的写法，别的给英文的。 */
class CoreLocaleTest {
    @Test
    fun chineseGetsAChineseLangAndEverythingElseEnglish() {
        assertEquals(mapOf("LANG" to "zh_CN.UTF-8"), CoreLocale.environment(Locale.SIMPLIFIED_CHINESE))
        assertEquals("zh_CN.UTF-8", CoreLocale.lang(Locale.forLanguageTag("zh")))
        assertEquals("zh_TW.UTF-8", CoreLocale.lang(Locale.forLanguageTag("zh-TW")))
        assertEquals("zh_CN.UTF-8", CoreLocale.lang(Locale.forLanguageTag("zh-Hans-CN")))
        assertEquals("en_US.UTF-8", CoreLocale.lang(Locale.US))
        assertEquals("en_US.UTF-8", CoreLocale.lang(Locale.GERMANY))
        assertEquals("en_US.UTF-8", CoreLocale.lang(Locale.ROOT))
    }
}
