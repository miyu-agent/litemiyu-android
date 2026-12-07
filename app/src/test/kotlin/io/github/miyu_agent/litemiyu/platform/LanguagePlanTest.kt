package io.github.miyu_agent.litemiyu.platform

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 应用换了语言以后什么时候写核心的配置、什么时候重起核心、什么时候等（docs/02 第二十六节）。 */
class LanguagePlanTest {
    private val zhLang = "zh_CN.UTF-8"
    private val enLang = "en_US.UTF-8"

    @Test
    fun sameLanguageWritesNothingAndDoesNotRelaunch() {
        val p = LanguagePlan()
        p.connected()
        assertNull(p.check("zh", "auto", enLang, "zh-CN", enLang))
        assertEquals("zh-Hans", p.spoken)
        assertNull(p.wanted)
        assertFalse(p.ready(onChat = true, busy = false))
    }

    @Test
    fun switchingTheAppToEnglishWritesFirstThenRelaunchesOnceTheConfigReadsBack() {
        val p = LanguagePlan()
        p.connected()
        assertNull(p.check("zh", "auto", zhLang, "zh-CN", zhLang))
        // 人在系统设置里把应用换成英文：先写，写好以前不重起（重起了核心读到的还是 zh）
        assertEquals("en", p.check("zh", "auto", zhLang, "en", enLang))
        assertEquals("en", p.wanted)
        assertFalse(p.ready(onChat = true, busy = false))
        // 读回来是 en 了：重起
        assertNull(p.check("en", "auto", zhLang, "en", enLang))
        assertTrue(p.ready(onChat = true, busy = false))
        p.relaunched()
        assertNull(p.wanted)
        // 重起以后核心照 en 起来：对上了，不再写、不再重起
        p.connected()
        assertNull(p.check("en", "auto", enLang, "en", enLang))
        assertEquals("en", p.spoken)
        assertNull(p.wanted)
    }

    @Test
    fun configWrittenEarlierInThisRunStillRelaunches() {
        // 设置「通用」里改了界面语言（配置当场就是 en），这个核心起来时说的是中文：还要重起
        val p = LanguagePlan()
        p.connected()
        assertNull(p.check("zh", "auto", zhLang, "zh-CN", zhLang))
        assertNull(p.check("en", "auto", zhLang, "en", enLang))
        assertEquals("en", p.wanted)
        assertTrue(p.ready(onChat = true, busy = false))
    }

    @Test
    fun followingTheSystemNeedsNoWriteButStillRelaunches() {
        // 应用跟随系统（配置是 auto），系统从中文换成英文：配置不用写，起核心时给的 LANG 变了，要重起
        val p = LanguagePlan()
        p.connected()
        assertNull(p.check("auto", "auto", zhLang, null, zhLang))
        assertEquals("zh-Hans", p.spoken)
        assertNull(p.check(null, "auto", zhLang, "", enLang))
        assertEquals("en", p.wanted)
        assertTrue(p.ready(onChat = true, busy = false))
    }

    @Test
    fun goingBackToFollowingTheSystemWritesAuto() {
        // 应用原来单独选了中文（配置 zh），改回跟随系统、系统是英文：写 auto，重起以后照 LANG 说英文
        val p = LanguagePlan()
        p.connected()
        assertNull(p.check("zh", "auto", enLang, "zh-CN", zhLang))
        assertEquals("auto", p.check("zh", "auto", enLang, "", enLang))
        assertEquals("en", p.wanted)
        assertNull(p.check("auto", "auto", enLang, "", enLang))
        assertTrue(p.ready(onChat = true, busy = false))
    }

    @Test
    fun waitsForTheChatPageAndForTheSettingsToBeFree() {
        val p = LanguagePlan()
        p.connected()
        p.check("en", "auto", enLang, "en", enLang)
        assertNull(p.check("zh", "auto", enLang, "zh-CN", zhLang))
        assertEquals("zh-Hans", p.wanted)
        // 在设置里（改模型、添加模型的表单）、设置那边有操作在跑：等
        assertFalse(p.ready(onChat = false, busy = false))
        assertFalse(p.ready(onChat = true, busy = true))
        // 回到对话页：重起（核心闲不闲由 Engine 再看，不闲的不调 relaunched，下一次还 ready）
        assertTrue(p.ready(onChat = true, busy = false))
        assertTrue(p.ready(onChat = true, busy = false))
    }

    @Test
    fun aBusySettingsHubDefersTheWriteUntilItIsFree() {
        val p = LanguagePlan()
        p.connected()
        p.check("en", "auto", enLang, "en", enLang)
        assertNull(p.check("en", "auto", enLang, "zh-CN", zhLang, busy = true))
        assertFalse(p.ready(onChat = true, busy = false))
        assertEquals("zh", p.check("en", "auto", enLang, "zh-CN", zhLang, busy = false))
    }

    @Test
    fun aRejectedWriteIsNotRetriedOnTheSameCoreAndNothingRelaunches() {
        val p = LanguagePlan()
        p.connected()
        p.check("en", "auto", enLang, "en", enLang)
        assertEquals("zh", p.check("en", "auto", enLang, "zh-CN", zhLang))
        // 核心拒了（配置还是 en）：回前台、配置变化再查也不再写，不重起
        repeat(3) { assertNull(p.check("en", "auto", enLang, "zh-CN", zhLang)) }
        assertFalse(p.ready(onChat = true, busy = false))
    }

    @Test
    fun aRelaunchThatDidNotTakeIsNotRepeated() {
        // 跟随系统、系统换成中文，重起了：核心照旧说英文（比如它不认这个 LANG）。不再为中文一直重起
        val p = LanguagePlan()
        p.connected()
        p.check("auto", "auto", enLang, null, enLang)
        p.check("auto", "auto", enLang, null, zhLang)
        assertTrue(p.ready(onChat = true, busy = false))
        p.relaunched()
        repeat(3) {
            p.connected()
            assertNull(p.check("auto", "auto", enLang, null, zhLang))
            assertEquals("en", p.spoken)
            assertNull(p.wanted)
            assertFalse(p.ready(onChat = true, busy = false))
        }
    }

    @Test
    fun afterAFailedRelaunchSwitchingAwayAndBackTriesOnceMore() {
        val p = LanguagePlan()
        p.connected()
        p.check("auto", "auto", enLang, null, enLang)
        p.check("auto", "auto", enLang, null, zhLang)
        p.relaunched()
        p.connected()
        p.check("auto", "auto", enLang, null, zhLang)
        assertNull(p.wanted)
        // 换回英文（核心正在说的）：对上了；再换成中文：重新算一次
        p.check("auto", "auto", enLang, null, enLang)
        assertNull(p.wanted)
        p.check("auto", "auto", enLang, null, zhLang)
        assertEquals("zh-Hans", p.wanted)
    }

    @Test
    fun switchingBackAndForthRelaunchesEachTime() {
        val p = LanguagePlan()
        var config = "zh"
        var lang = zhLang
        for (to in listOf("en", "zh", "en")) {
            p.connected()
            p.check(config, "auto", lang, if (config == "zh") "zh-CN" else "en", lang)
            val toLang = if (to == "zh") zhLang else enLang
            val tags = if (to == "zh") "zh-CN" else "en"
            assertEquals(to, p.check(config, "auto", lang, tags, toLang))
            config = to
            assertNull(p.check(config, "auto", lang, tags, toLang))
            assertTrue("$config", p.ready(onChat = true, busy = false))
            p.relaunched()
            lang = toLang
        }
    }

    @Test
    fun aSecondSwitchBeforeTheRelaunchLandsOnlyNeedsTheFinalLanguage() {
        // 中 → 英，写好了但还没重起（核心在忙），又换回中文：配置写回 zh，核心本来就在说中文，不用重起
        val p = LanguagePlan()
        p.connected()
        p.check("zh", "auto", zhLang, "zh-CN", zhLang)
        assertEquals("en", p.check("zh", "auto", zhLang, "en", enLang))
        assertNull(p.check("en", "auto", zhLang, "en", enLang))
        assertEquals("en", p.wanted)
        assertEquals("zh", p.check("en", "auto", zhLang, "zh-CN", zhLang))
        assertNull(p.wanted)
        assertNull(p.check("zh", "auto", zhLang, "zh-CN", zhLang))
        assertFalse(p.ready(onChat = true, busy = false))
    }

    @Test
    fun theLanguageShownWinsWhileTheSavedOneLagsBehind() {
        // 记着的和显示的对得上：照记着的（单独选的、跟随系统的）
        assertEquals("zh-CN", LanguageRule.appTags("zh-CN", "zh-CN", "en-US"))
        assertEquals("", LanguageRule.appTags("", "en-US", "en-US"))
        assertNull(LanguageRule.appTags(null, "zh-Hans-CN", "zh-CN"))
        assertEquals("en,zh-CN", LanguageRule.appTags("en,zh-CN", "en", "zh-CN"))
        // 刚在系统设置里换了，LocaleManager 还是旧的（实测）：照显示的
        assertEquals("en", LanguageRule.appTags("zh-CN", "en", "en-US"))
        assertEquals("zh-CN", LanguageRule.appTags("en", "zh-CN", "en-US"))
        assertEquals("zh-CN", LanguageRule.appTags("", "zh-CN", "en-US"))
        // 德语算英文那一家（应用只有两份字），不当成对不上
        assertEquals("de-DE", LanguageRule.appTags("de-DE", "de-DE", "zh-CN"))
        assertEquals("en", LanguageRule.coreValue(LanguageRule.appTags("de-DE", "en", "zh-CN")))
    }

    @Test
    fun belowAndroid13TheLanguageTheAppSavedIsTheOne() {
        // Android 12 及以下：应用这个 Context 的配置一直是系统的语言（en-US），刚在设置里选的中文照记着的算，不写回 en
        assertEquals("zh-CN", LanguageRule.appTags("zh-CN", "en-US", "en-US", systemRecord = false))
        assertEquals("zh", LanguageRule.coreValue(LanguageRule.appTags("zh-CN", "en-US", "en-US", systemRecord = false)))
        assertEquals("en", LanguageRule.appTags("en", "zh-CN", "zh-CN", systemRecord = false))
        // 跟随系统（没记）的是 auto
        assertNull(LanguageRule.appTags(null, "zh-CN", "zh-CN", systemRecord = false))
        assertEquals("auto", LanguageRule.coreValue(LanguageRule.appTags(null, "en-US", "zh-CN", systemRecord = false)))
    }

    @Test
    fun spokenFollowsTheConfigThenTheLaunchLanguage() {
        assertEquals("zh-Hans", LanguageRule.spoken("zh", enLang))
        assertEquals("en", LanguageRule.spoken("en", zhLang))
        assertEquals("zh-Hans", LanguageRule.spoken("auto", "zh_TW.UTF-8"))
        assertEquals("en", LanguageRule.spoken("auto", enLang))
        assertEquals("en", LanguageRule.spoken(null, null))
        assertEquals("en", LanguageRule.spoken("ja", zhLang))
    }
}
