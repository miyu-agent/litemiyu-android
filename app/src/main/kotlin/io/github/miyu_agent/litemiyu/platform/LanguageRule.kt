package io.github.miyu_agent.litemiyu.platform

/**
 * 应用的语言和核心的 `ui.language` 怎么对上（不碰 Android，JVM 测试守着；[LanguageSync] 用它）。语言用 BCP-47 标签，挑哪种照
 * [LanguageTable]（docs/04-多语言.md）。
 *
 * 以应用现在的语言为准：人可能在系统设置的「应用语言」里单独给 LiteMiyu 选过语言（Android 13 起），这时核心的那一项还是原来的值，
 * 核心说的话（出错的原因、设置项的名字和说明）和应用的字一中一英。
 */
object LanguageRule {
    const val KEY = "ui.language"
    const val AUTO = "auto"

    /**
     * 应用自己选的语言（语言标签，逗号隔开，先后算数；空的是跟随系统）换成核心的值：跟随系统是 `auto`；单独选了的照两边都有的语言挑
     * （[LanguageTable.resolve]，[core] 是核心声明的语言，没声明是 null），再换成核心选项里的那个值（[choices]；没给的：简体 `zh`、英文 `en`）。
     * 选了两边都没有的语言（日文、繁体而核心没有繁体）时应用显示的是英文，核心也说英文。
     */
    fun coreValue(appTags: String?, core: Collection<String>? = null, choices: Collection<String> = emptyList()): String {
        val tags = LanguageTable.split(appTags)
        if (tags.isEmpty()) return AUTO
        return LanguageTable.coreValue(LanguageTable.resolve(tags, LanguageTable.available(core)), choices)
    }

    /**
     * 应用自己选的语言（交给 [coreValue] 的语言标签，跟随系统是空的）。[saved] 是系统记着的应用语言（Android 13 起 `LocaleManager`，
     * 以下是应用自己记的），[shown] 是系统给应用的配置里的语言（Android 13 起单独选了的就是它；不是应用照 [LanguageTable] 换过的那一份），
     * [system] 是系统的语言。
     *
     * 实测（API 37 模拟器）：系统设置里换了应用语言，应用收到配置变化的那一刻，`LocaleManager` 读到的还是换以前的值，回前台时
     * 才是新的。所以两边对不上时以配置里的为准：记着的和配置里的是同一种语言就照记着的；记着「跟随系统」、配置里的就是系统的语言也照记着的；
     * 别的（记着的还没跟上）当成单独选了配置里的那一种。
     *
     * [systemRecord] 为假（Android 12 及以下）时照记着的：那时语言是应用自己记的（[AppLanguage]），系统里没有另一处能改；
     * 系统给应用的配置一直是系统的语言，拿它当「显示的」会把刚选的中文判成对不上、马上写回 `en`（帮手一百零八，Android 10 模拟器上实测）。
     */
    fun appTags(saved: String?, shown: String, system: String, systemRecord: Boolean = true): String? {
        if (!systemRecord) return saved
        val first = LanguageTable.split(saved).firstOrNull()
        return when {
            first != null && family(first) == family(shown) -> saved
            first == null && family(shown) == family(system) -> saved
            else -> shown
        }
    }

    /**
     * 人刚在应用的设置里选了 [pending]（Android 13 起写进了 `LocaleManager`，空的是跟随系统），系统给应用的配置（[shown]）跟上了没有。
     * 没跟上的那几十毫秒里以刚选的为准（[appTags] 的「以配置为准」是给系统设置里改的那条路的，这条路反过来：`LocaleManager` 先变、配置后到；
     * 不这样的话会把刚选的中文判成英文写回核心，下一刻再写回中文。帮手一百二十四在 Android 13 模拟器上实测）。
     */
    fun caughtUp(pending: String, shown: String, system: String): Boolean {
        val first = LanguageTable.split(pending).firstOrNull() ?: return family(shown) == family(system)
        return family(first) == family(shown)
    }

    /** 应用分得开的语言：照 [LanguageTable] 挑出来是同一种的算一家（应用只有那几套字）。 */
    private fun family(tag: String): String = coreValue(tag)

    /** 核心现在的值（[value]，没写过的是 [default]）和应用要的 [want] 不一样时要写。 */
    fun needsWrite(value: Any?, default: Any?, want: String): Boolean = (value ?: default ?: AUTO).toString() != want

    /**
     * 核心说哪种语言（标签）：`ui.language` 是 [value]（没有的当「跟随系统」）；跟随系统时照起它时给的 `LANG`（[lang]）。
     * [core] 是核心在握手里声明的语言：没声明（现在的核心）照它的老规矩，`LANG` 是 `zh` 开头的说简体、别的说英文，配置里认不出的值说英文
     * （核心 `lm2-ui/src/language.rs` 的 `detect`）；声明了的照 [LanguageTable.resolve] 在它的语言里挑。核心在握手里直接说了这一次用哪种的，
     * 以它说的为准（[LanguagePlan.check] 的 `declared`），不用这里推。
     */
    fun spoken(value: Any?, lang: String?, core: Collection<String>? = null): String {
        val v = (value ?: AUTO).toString()
        if (core == null) {
            if (v == AUTO) return if (lang?.lowercase()?.startsWith("zh") == true) LanguageTable.SIMPLIFIED else LanguageTable.ENGLISH
            return LanguageTable.normalize(v)?.takeIf { it in LanguageTable.CORE_DEFAULT } ?: LanguageTable.ENGLISH
        }
        val have = (core.mapNotNull { LanguageTable.normalize(it) } + LanguageTable.ENGLISH).toSet()
        return LanguageTable.resolve(listOf(if (v == AUTO) lang.orEmpty() else v), have)
    }
}
