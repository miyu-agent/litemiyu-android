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

    /** 核心现在的值（[value]，没写过的是 [default]）和应用要的 [want] 不一样时要写。 */
    fun needsWrite(value: Any?, default: Any?, want: String): Boolean = (value ?: default ?: AUTO).toString() != want
}
