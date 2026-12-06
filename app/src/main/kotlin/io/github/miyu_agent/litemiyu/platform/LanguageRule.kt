package io.github.miyu_agent.litemiyu.platform

/**
 * 应用的语言和核心的 `ui.language` 怎么对上（不碰 Android，JVM 测试守着；[LanguageSync] 用它）。
 *
 * 以应用现在的语言为准：人可能在系统设置的「应用语言」里单独给 LiteMiyu 选过语言（Android 13 起），这时核心的那一项还是原来的值，
 * 核心说的话（出错的原因、设置项的名字和说明）和应用的字一中一英。
 */
object LanguageRule {
    const val KEY = "ui.language"
    const val AUTO = "auto"

    /**
     * 应用自己选的语言（语言标签，逗号隔开，第一个算数；空的是跟随系统）换成核心的值：跟随系统是 `auto`，中文是 `zh`，
     * 别的都是 `en`（应用只有英文和简体中文两份字，选了别的语言时应用显示的是英文）。
     */
    fun coreValue(appTags: String?): String {
        val first = appTags?.split(',')?.map { it.trim() }?.firstOrNull { it.isNotEmpty() } ?: return AUTO
        return if (first.lowercase().let { it == "zh" || it.startsWith("zh-") || it.startsWith("zh_") }) "zh" else "en"
    }

    /**
     * 应用自己选的语言（交给 [coreValue] 的语言标签，跟随系统是空的）。[saved] 是系统记着的应用语言（Android 13 起 `LocaleManager`，
     * 以下是应用自己记的），[shown] 是应用现在显示的语言（进程的配置），[system] 是系统的语言。
     *
     * 实测（API 37 模拟器）：系统设置里换了应用语言，应用收到配置变化、界面重建的那一刻，`LocaleManager` 读到的还是换以前的值，回前台时
     * 才是新的。所以两边对不上时以应用现在显示的为准：记着的和显示的是同一种语言就照记着的；记着「跟随系统」、显示的就是系统的语言也照记着的；
     * 别的（记着的还没跟上）当成单独选了显示的那一种。
     *
     * [systemRecord] 为假（Android 12 及以下）时照记着的：那时语言是应用自己记的（[AppLanguage]），Activity 起来时照它换，系统里没有另一处能改；
     * 进程的配置（应用这个 Context 的）一直是系统的语言，拿它当「显示的」会把刚选的中文判成对不上、马上写回 `en`（帮手一百零八，Android 10 模拟器上实测）。
     */
    fun appTags(saved: String?, shown: String, system: String, systemRecord: Boolean = true): String? {
        if (!systemRecord) return saved
        val first = saved?.split(',')?.map { it.trim() }?.firstOrNull { it.isNotEmpty() }
        return when {
            first != null && family(first) == family(shown) -> saved
            first == null && family(shown) == family(system) -> saved
            else -> shown
        }
    }

    /** 应用分得开的语言：中文一种，别的都算英文（应用只有这两份字）。 */
    private fun family(tag: String): String = coreValue(tag)

    /** 核心现在的值（[value]，没写过的是 [default]）和应用要的 [want] 不一样时要写。 */
    fun needsWrite(value: Any?, default: Any?, want: String): Boolean = (value ?: default ?: AUTO).toString() != want

    /**
     * 核心说哪种语言（`zh`、`en`）：`ui.language` 是 [value]（没有的当「跟随系统」）；跟随系统时照起它时给的 `LANG`（[lang]），
     * `zh` 开头是中文，别的（没给的）是英文（核心 `lm2-ui/src/language.rs` 的 `detect`；应用只给 `LANG`，[io.github.miyu_agent.litemiyu.engine.CoreLocale]）。
     */
    fun spoken(value: Any?, lang: String?): String = when (val v = (value ?: AUTO).toString()) {
        AUTO -> if (lang?.lowercase()?.startsWith("zh") == true) "zh" else "en"
        else -> if (v == "zh") "zh" else "en"
    }
}
