package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.platform.LanguageTable
import java.util.Locale

/**
 * 告诉核心用哪种语言说话。核心的 `ui.language` 默认是「跟随系统」：它照 `LC_ALL`、`LC_MESSAGES`、`LANG` 里第一个不空的认，
 * `zh` 开头的是中文，别的是英文（litemiyu2 `lm2-ui/src/language.rs`、`lm2/src/cli/words.rs`）。Android 的应用进程里没有这几个
 * 变量，不给的话核心给人看的话（出错的原因、设置项的名字和说明、配置读不懂的 `broken`）在中文手机上也是英文。
 *
 * 只给 `LANG`（最弱的那一个，不影响核心跑的命令的别的区域设置），照起核心那一刻定下来的界面语言（标签，
 * [io.github.miyu_agent.litemiyu.platform.AppLanguage.current]）：怎么写只在 [LanguageTable.lang] 一处（核心「应用怎么明说用哪种」的约定
 * 定了以后换那一处）。应用开着的时候语言变了，核心在闲着的时候重起（[io.github.miyu_agent.litemiyu.platform.LanguageSync]）才跟上。
 */
object CoreLocale {
    /** 起正在跑的这个核心时给的 `LANG`（还没起过是 null）；核心的 `ui.language` 是「跟随系统」时它说哪种语言看这个。 */
    @Volatile
    var launched: String? = null
        private set

    /** 起核心时给的环境变量：界面语言是 [tag]。 */
    fun environment(tag: String): Map<String, String> = lang(tag).let { launched = it; mapOf("LANG" to it) }

    /** 只有一个区域设置 [locale] 时（[core] 是核心声明的语言，没声明是 null）。 */
    fun environment(locale: Locale, core: Collection<String>? = null): Map<String, String> = environment(tagOf(locale, core))

    /** 界面语言是 [tag] 时给的 `LANG`。 */
    fun lang(tag: String): String = LanguageTable.lang(tag)

    /** 只有一个区域设置 [locale] 时给的 `LANG`：照 [LanguageTable.resolve] 挑（繁体而核心没有繁体的是英文）。 */
    fun lang(locale: Locale, core: Collection<String>? = null): String = lang(tagOf(locale, core))

    private fun tagOf(locale: Locale, core: Collection<String>?): String =
        LanguageTable.resolve(listOf(locale.toLanguageTag()), LanguageTable.available(core))
}
