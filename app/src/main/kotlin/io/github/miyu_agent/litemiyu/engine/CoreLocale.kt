package io.github.miyu_agent.litemiyu.engine

import java.util.Locale

/**
 * 告诉核心用哪种语言说话。核心的 `ui.language` 默认是「跟随系统」：它照 `LC_ALL`、`LC_MESSAGES`、`LANG` 里第一个不空的认，
 * `zh` 开头的是中文，别的是英文（litemiyu2 `lm2-ui/src/language.rs`、`lm2/src/cli/words.rs`）。Android 的应用进程里没有这几个
 * 变量，不给的话核心给人看的话（出错的原因、设置项的名字和说明、配置读不懂的 `broken`）在中文手机上也是英文。
 *
 * 只给 `LANG`（最弱的那一个，不影响核心跑的命令的别的区域设置）。照起核心那一刻应用的语言；应用开着的时候系统语言变了，
 * 下次起核心才跟上。
 */
object CoreLocale {
    fun environment(locale: Locale): Map<String, String> = mapOf("LANG" to lang(locale))

    /** 中文给 `zh_CN.UTF-8` 这样的写法（带地区的照地区，例如 `zh_TW.UTF-8`），别的都给 `en_US.UTF-8`。 */
    fun lang(locale: Locale): String =
        if (locale.language == "zh") "zh_${locale.country.ifEmpty { "CN" }}.UTF-8" else "en_US.UTF-8"
}
