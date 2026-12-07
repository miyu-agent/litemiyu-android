package io.github.miyu_agent.litemiyu.platform

import java.util.Locale

/**
 * 界面语言的那张表和挑语言的规矩（docs/04-多语言.md；不碰 Android，JVM 测试守着）。
 *
 * 语言一律用 BCP-47 标签：`en`、`zh-Hans`、`zh-Hant`……应用有哪些语言是 [APP]（每一种有一套资源目录），核心有哪些语言是它在握手里
 * 声明的（没声明的当成 [CORE_DEFAULT]）。实际用哪种只在一处定（[resolve]）：从两边都有的里面，照系统（或者人选的）语言的先后挑第一个有的；
 * 应用自己的字、告诉核心的语言（[lang]）、运行状态的词和发行版的名字（[words]）都从它来，两边永远是同一种。
 *
 * 加一种语言：应用加一套资源目录、在 [APP] 里登记一行、`res/xml/locales_config.xml` 照「两边都有的」加；核心声明了它就自动能用。
 */
object LanguageTable {
    /**
     * 一种语言。[tag] 是标签；[locale] 是应用的字用这种语言时给资源的区域设置（也是 Android 13 起写进系统「应用语言」、
     * Android 12 及以下记在应用偏好里的写法，`locales_config.xml` 里列的也是它）；[lang] 是告诉核心时给的 `LANG`（[lang]）；
     * [words] 是 `res/raw/pulse.json`、`assets/linux/distros.json` 里这种语言的键；[res] 是它的资源目录（单元测试 StringsCompleteTest
     * 核对目录和这张表一一对得上）。
     */
    class Entry(val tag: String, val locale: String, val lang: String, val words: String, val res: String)

    const val ENGLISH = "en"
    const val SIMPLIFIED = "zh-Hans"
    const val TRADITIONAL = "zh-Hant"

    /**
     * 应用有的语言（每一种有一套资源目录）。英文是默认的那一套，什么都对不上时用它。繁体中文是照简体生成的（tools/gen-zh-hant.sh）；
     * 现在的核心没有繁体，两边都有的里面没有它，用不上（核心声明了就自动用上）。
     */
    val APP: List<Entry> = listOf(
        Entry(ENGLISH, "en", "en_US.UTF-8", "en", "values"),
        Entry(SIMPLIFIED, "zh-CN", "zh_CN.UTF-8", "zh", "values-zh-rCN"),
        Entry(TRADITIONAL, "zh-TW", "zh_TW.UTF-8", "zh-Hant", "values-b+zh+Hant"),
    )

    /** 核心没在握手里声明 `languages` 时当它有这些（现在的核心：英文和简体中文）。 */
    val CORE_DEFAULT: List<String> = listOf(ENGLISH, SIMPLIFIED)

    fun entry(tag: String): Entry? = APP.firstOrNull { it.tag == tag }

    /**
     * 一个区域设置（系统的、人选的、核心配置里的旧值）认成表里的写法：中文照文字分简繁（`zh-Hant`、`zh-TW`、`zh-HK`、`zh-MO` 是繁体，
     * `zh-Hans`、`zh-CN`、`zh-SG`、只写 `zh` 的是简体），别的语言是语言加文字（有的话）。认不出的（空的、`auto`）是 null。
     * 下划线当连字符（`zh_TW`）。
     */
    fun normalize(tag: String?): String? {
        val t = tag?.trim()?.substringBefore('.')?.replace('_', '-')
        if (t.isNullOrEmpty() || t.equals("auto", ignoreCase = true)) return null
        val l = Locale.forLanguageTag(t)
        val language = l.language.lowercase()
        if (language.isEmpty() || language == "und") return null
        if (language == "zh") {
            return when {
                l.script.equals("Hant", ignoreCase = true) -> TRADITIONAL
                l.script.equals("Hans", ignoreCase = true) -> SIMPLIFIED
                l.country.uppercase() in HANT_REGIONS -> TRADITIONAL
                else -> SIMPLIFIED
            }
        }
        return if (l.script.isEmpty()) language else "$language-${l.script}"
    }

    /** 往上一级找的先后（标准的回落）：`pt-BR`、`sr-Latn` 这类先自己、再只看语言；中文的简繁不互相回落（繁体找不到繁体回英文，不回简体）。 */
    private fun chain(tag: String): List<String> =
        if (tag.startsWith("zh-")) listOf(tag) else listOf(tag, tag.substringBefore('-')).distinct()

    /** 两边都有的语言（照 [APP] 的先后）；英文一直在（应用默认的那一套，核心也一直有）。[core] 是核心声明的，没声明是 null。 */
    fun available(core: Collection<String>?): List<String> {
        val c = (core ?: CORE_DEFAULT).mapNotNull { normalize(it) }.toSet()
        return APP.map { it.tag }.filter { it == ENGLISH || it in c }
    }

    /**
     * 实际用哪种：照 [preferred]（系统或者人选的语言，先后算数）挑第一个在 [available] 里的（自己没有的往上一级找，[chain]）；
     * 都没有的是英文。
     */
    fun resolve(preferred: List<String>, available: Collection<String>): String {
        for (p in preferred) {
            val tag = normalize(p) ?: continue
            chain(tag).firstOrNull { it in available }?.let { return it }
        }
        return ENGLISH
    }

    /** 逗号隔开的一串标签拆开（系统、`LocaleManager` 给的那种写法）。 */
    fun split(tags: String?): List<String> = tags?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()

    /** 告诉核心说 [tag] 这种语言时给的 `LANG`（现在的核心只认是不是 `zh` 开头；核心的约定定了以后只改这一处和表里的 [Entry.lang]）。 */
    fun lang(tag: String): String = entry(tag)?.lang ?: entry(ENGLISH)!!.lang

    /** 运行状态的词、发行版的名字这些带语言的数据里 [tag] 用哪个键。 */
    fun words(tag: String): String = entry(tag)?.words ?: ENGLISH

    /**
     * [tag] 写进核心的 `ui.language` 时用哪个值：核心给的选项（[choices]）里认得出是这种语言的那一个（旧值 `zh` 是简体）；
     * 没给选项的照现在的核心：简体是 `zh`，英文是 `en`，别的就是标签。
     */
    fun coreValue(tag: String, choices: Collection<String> = emptyList()): String =
        choices.firstOrNull { normalize(it) == tag } ?: when (tag) {
            SIMPLIFIED -> "zh"
            else -> tag
        }

    private val HANT_REGIONS = setOf("TW", "HK", "MO")
}
