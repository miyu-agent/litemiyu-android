package io.github.miyu_agent.litemiyu.platform

import io.github.miyu_agent.litemiyu.acp.CoreLanguages
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 界面语言只在一处定（[LanguageTable]，docs/04-多语言.md）：标签怎么认、照先后挑、回落、告诉核心的写法、握手里那一格。 */
class LanguageTableTest {
    private val now = LanguageTable.available(null)

    @Test
    fun tagsAreReadTheStandardWay() {
        assertEquals("zh-Hant", LanguageTable.normalize("zh-TW"))
        assertEquals("zh-Hant", LanguageTable.normalize("zh-HK"))
        assertEquals("zh-Hant", LanguageTable.normalize("zh-MO"))
        assertEquals("zh-Hant", LanguageTable.normalize("zh-Hant"))
        assertEquals("zh-Hant", LanguageTable.normalize("zh-Hant-HK"))
        assertEquals("zh-Hant", LanguageTable.normalize("zh_TW.UTF-8"))
        assertEquals("zh-Hans", LanguageTable.normalize("zh-CN"))
        assertEquals("zh-Hans", LanguageTable.normalize("zh-SG"))
        assertEquals("zh-Hans", LanguageTable.normalize("zh"))
        assertEquals("zh-Hans", LanguageTable.normalize("zh-Hans-CN"))
        // 台湾的简体（有文字的以文字为准）
        assertEquals("zh-Hans", LanguageTable.normalize("zh-Hans-TW"))
        assertEquals("en", LanguageTable.normalize("en-GB"))
        assertEquals("en", LanguageTable.normalize("en_US.UTF-8"))
        assertEquals("ja", LanguageTable.normalize("ja-JP"))
        assertEquals("sr-Latn", LanguageTable.normalize("sr-Latn-RS"))
        assertNull(LanguageTable.normalize("auto"))
        assertNull(LanguageTable.normalize(""))
        assertNull(LanguageTable.normalize(null))
        assertNull(LanguageTable.normalize("und"))
    }

    @Test
    fun eachSystemLanguageLandsOnOneLanguage() {
        // 用户报的：繁体的手机上应用的字是英文、核心的字是简体。现在两边都照这一个结果
        assertEquals("en", LanguageTable.resolve(listOf("zh-Hant-TW"), now))
        assertEquals("en", LanguageTable.resolve(listOf("zh-TW"), now))
        assertEquals("en", LanguageTable.resolve(listOf("zh-HK"), now))
        assertEquals("en", LanguageTable.resolve(listOf("zh-MO"), now))
        assertEquals("zh-Hans", LanguageTable.resolve(listOf("zh-SG"), now))
        assertEquals("zh-Hans", LanguageTable.resolve(listOf("zh-CN"), now))
        assertEquals("zh-Hans", LanguageTable.resolve(listOf("zh"), now))
        assertEquals("en", LanguageTable.resolve(listOf("ja-JP"), now))
        assertEquals("en", LanguageTable.resolve(listOf("en-US"), now))
        assertEquals("en", LanguageTable.resolve(listOf("en-GB"), now))
        // 照先后：前面的没有，用后面第一个有的
        assertEquals("en", LanguageTable.resolve(listOf("zh-TW", "en-US"), now))
        assertEquals("zh-Hans", LanguageTable.resolve(listOf("ja-JP", "zh-CN"), now))
        // 繁体找不到繁体不回简体；人把简体也列上了的才用简体
        assertEquals("en", LanguageTable.resolve(listOf("zh-TW", "ja-JP"), now))
        assertEquals("zh-Hans", LanguageTable.resolve(listOf("zh-TW", "zh-CN"), now))
        // 什么都没有的是英文
        assertEquals("en", LanguageTable.resolve(emptyList(), now))
        assertEquals("en", LanguageTable.resolve(listOf("und", ""), now))
    }

    @Test
    fun otherLanguagesFallBackOneLevelUp() {
        assertEquals("pt", LanguageTable.resolve(listOf("pt-BR"), listOf("en", "pt")))
        assertEquals("sr", LanguageTable.resolve(listOf("sr-Latn-RS"), listOf("en", "sr")))
        assertEquals("sr-Latn", LanguageTable.resolve(listOf("sr-Latn-RS"), listOf("en", "sr", "sr-Latn")))
        // 简繁不互相回落（两个方向都不）
        assertEquals("en", LanguageTable.resolve(listOf("zh-CN"), listOf("en", "zh-Hant")))
        assertEquals("en", LanguageTable.resolve(listOf("zh-TW"), listOf("en", "zh-Hans")))
    }

    @Test
    fun onlyLanguagesBothSidesHaveCount() {
        // 现在的核心不声明：当成英文和简体中文
        assertEquals(listOf("en", "zh-Hans"), LanguageTable.available(null))
        assertEquals(listOf("en", "zh-Hans"), LanguageTable.CORE_DEFAULT)
        // 核心只有英文：简体也不用（应用有、核心没有）
        assertEquals(listOf("en"), LanguageTable.available(listOf("en")))
        assertEquals("en", LanguageTable.resolve(listOf("zh-CN"), LanguageTable.available(listOf("en"))))
        // 旧的写法 zh 认成简体；核心有、应用没有的（日文）不算；英文一直在
        assertEquals(listOf("en", "zh-Hans"), LanguageTable.available(listOf("zh")))
        assertEquals(listOf("en"), LanguageTable.available(listOf("ja")))
        assertEquals(listOf("en"), LanguageTable.available(emptyList()))
    }

    @Test
    fun theTableIsConsistent() {
        // 每一种：给资源的区域设置认回来还是它自己（资源、系统的「应用语言」、locales_config 用的是这个写法）
        for (e in LanguageTable.APP) {
            assertEquals(e.tag, LanguageTable.normalize(e.locale))
            assertEquals(e.tag, LanguageTable.normalize(e.lang))
            assertEquals(e.tag, LanguageTable.normalize(e.tag))
        }
        assertEquals("en", LanguageTable.APP.first().tag)
        assertEquals("zh_CN.UTF-8", LanguageTable.lang("zh-Hans"))
        assertEquals("en_US.UTF-8", LanguageTable.lang("en"))
        assertEquals("en_US.UTF-8", LanguageTable.lang("ja"))
        assertEquals("zh", LanguageTable.words("zh-Hans"))
        assertEquals("en", LanguageTable.words("en"))
        assertEquals("en", LanguageTable.words("ja"))
    }

    @Test
    fun theCoreValueComesFromTheCoresChoices() {
        // 现在的核心：auto、zh、en（旧值 zh 是简体）
        assertEquals("zh", LanguageTable.coreValue("zh-Hans", listOf("auto", "zh", "en")))
        assertEquals("en", LanguageTable.coreValue("en", listOf("auto", "zh", "en")))
        // 以后核心直接给标签：照它给的
        assertEquals("zh-Hans", LanguageTable.coreValue("zh-Hans", listOf("auto", "zh-Hans", "zh-Hant", "en")))
        assertEquals("zh-Hant", LanguageTable.coreValue("zh-Hant", listOf("auto", "zh-Hans", "zh-Hant", "en")))
        // 没给选项的照现在的核心
        assertEquals("zh", LanguageTable.coreValue("zh-Hans"))
        assertEquals("en", LanguageTable.coreValue("en"))
    }

    @Test
    fun theAppsOwnChoiceGoesThroughTheSameRule() {
        // 人单独给应用选了繁体（系统设置里、adb）：现在的核心没有繁体，应用和核心都是英文
        assertEquals("en", LanguageRule.coreValue("zh-TW"))
        assertEquals("zh", LanguageRule.coreValue("ja-JP,zh-CN"))
        assertEquals("zh", LanguageRule.coreValue("zh-TW,zh-CN"))
        assertEquals("auto", LanguageRule.coreValue(","))
        // 核心的选项是标签的：写标签
        assertEquals("zh-Hans", LanguageRule.coreValue("zh-CN", null, listOf("auto", "zh-Hans", "en")))
    }

    @Test
    fun aCoreThatDeclaresItsLanguagesIsTakenAtItsWord() {
        val hant = listOf("en", "zh-Hans", "zh-Hant")
        // 没声明（现在的核心）：照它的老规矩，zh 开头说简体
        assertEquals("zh-Hans", LanguageRule.spoken("auto", "zh_TW.UTF-8"))
        assertEquals("en", LanguageRule.spoken("zh-Hant", null))
        // 声明了：照它有的挑，繁体的 LANG 说繁体；没有繁体的说英文
        assertEquals("zh-Hant", LanguageRule.spoken("auto", "zh_TW.UTF-8", hant))
        assertEquals("en", LanguageRule.spoken("auto", "zh_TW.UTF-8", listOf("en", "zh-Hans")))
        assertEquals("zh-Hans", LanguageRule.spoken("zh", "en_US.UTF-8", hant))
        assertEquals("en", LanguageRule.spoken("ja", "zh_CN.UTF-8", hant))
        // 握手里说了这一次用哪种的，以它说的为准
        val p = LanguagePlan()
        p.connected()
        // （配置照旧要写成 en，不用重起：核心已经在说英文）
        assertEquals("en", p.check("zh", "auto", "zh_CN.UTF-8", "en", "en_US.UTF-8", declared = "en"))
        assertEquals("en", p.spoken)
        assertNull(p.wanted)
    }

    @Test
    fun theHandshakeFieldIsAListOfTagsAndTheOneInUse() {
        val lm = JSONObject("""{"languages":["en","zh-Hans"," "],"language":"zh-Hans"}""")
        assertEquals(CoreLanguages(listOf("en", "zh-Hans"), "zh-Hans"), CoreLanguages.parse(lm))
        assertEquals(CoreLanguages(listOf("en"), null), CoreLanguages.parse(JSONObject("""{"languages":["en"]}""")))
        // 没有这一格、空的、不是列表的：当成没声明
        assertNull(CoreLanguages.parse(JSONObject("""{"settings":1}""")))
        assertNull(CoreLanguages.parse(JSONObject("""{"languages":[]}""")))
        assertNull(CoreLanguages.parse(JSONObject("""{"languages":"en"}""")))
        assertNull(CoreLanguages.parse(null))
    }
}
