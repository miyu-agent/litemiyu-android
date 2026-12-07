package io.github.miyu_agent.litemiyu.platform

import android.app.LocaleManager
import android.content.Context
import android.content.ContextWrapper
import android.content.res.Configuration
import android.content.res.Resources
import android.os.Build
import android.os.LocaleList
import io.github.miyu_agent.litemiyu.BuildConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

/**
 * 这一刻的界面语言：只在这里定（docs/04-多语言.md）。照「人选的语言（没选是系统的语言）的先后」在应用和核心都有的语言里挑
 * （[LanguageTable.resolve]），结果是 [current]。应用自己的字用它（[resources]：应用、页面、前台服务的 `getResources` 都换成这一种的，
 * 不让 Android 自己去资源里匹配）、起核心时告诉核心的也是它（[io.github.miyu_agent.litemiyu.engine.CoreLocale]）、运行状态的词和发行版的
 * 名字也照它挑（[LanguageTable.words]）：两边永远是同一种。
 *
 * 人选的语言记在哪：设置里的「界面语言」（核心的 `ui.language`）和系统设置里的「应用语言」是同一个东西。Android 13 以上用系统的应用语言接口
 * （`LocaleManager`：人在系统设置里看得见；我们只在人在设置里改的时候写，跟随系统时不写，「挑出来是英文」也不写进去）；以下记在应用自己的偏好里。
 * 换了以后不重建页面：Compose 照 [current] 重画（`MainActivity`）。
 */
object AppLanguage {
    private const val PREFS = "app_language"
    private const val KEY = "tag"
    private const val KEY_CORE = "core_languages"
    private const val KEY_DEBUG_CORE = "debug_core_languages"

    private val _current = MutableStateFlow(LanguageTable.ENGLISH)

    /** 这一刻的界面语言（标签）。 */
    val current: StateFlow<String> = _current.asStateFlow()

    /** 给资源的区域设置（[LanguageTable.Entry.locale]，人选的语言里有同一种的照它，例如 `en-GB`）。 */
    @Volatile
    var locale: Locale = Locale.ENGLISH
        private set

    @Volatile
    private var app: Context? = null

    /** 核心声明的语言（上一次连上时的，记在偏好里：起核心以前就要知道）；没声明是 null。 */
    @Volatile
    private var core: List<String>? = null

    /** 起来的时候算一次（`LiteMiyuApp.onCreate` 最先调）。 */
    fun init(context: Context) {
        val a = context.applicationContext ?: context
        app = a
        core = LanguageTable.split(prefs(a).getString(KEY_CORE, null)).takeIf { it.isNotEmpty() }
        refresh()
    }

    /** 核心声明的语言（[LanguageTable.available] 用的；没声明是 null）。debug 包里可以用 [debugCore] 假装核心声明了别的。 */
    fun core(): List<String>? = debugCore() ?: core

    /** 重新算一次（配置变了、人改了、核心声明的变了）。变了交回真。 */
    fun refresh(): Boolean {
        val a = app ?: return false
        val preferred = preferred(a)
        val tag = LanguageTable.resolve(preferred, LanguageTable.available(core()))
        locale = preferred.map { Locale.forLanguageTag(it) }.firstOrNull { LanguageTable.normalize(it.toLanguageTag()) == tag }
            ?: Locale.forLanguageTag(LanguageTable.entry(tag)?.locale ?: tag)
        // 进程默认的区域设置也换成它：系统的日期、「19 分钟前」这类写法（DateUtils）照它，不照系统的语言。系统每次配置变化都把它
        // 设回系统的，所以每次重算都设（LiteMiyuApp.onConfigurationChanged 在配置变化时调）
        Locale.setDefault(locale)
        if (_current.value == tag) return false
        _current.value = tag
        return true
    }

    /** 核心在握手里声明的语言（[languages]，没有这一格是 null）：记下来，下次起核心以前就照它挑。变了交回真。 */
    fun coreDeclared(languages: List<String>?): Boolean {
        val a = app ?: return false
        if (languages == core) return false
        core = languages
        prefs(a).edit().putString(KEY_CORE, languages?.joinToString(",")).apply()
        return refresh()
    }

    /**
     * 人在设置里改了「界面语言」（核心的值 [value]：`auto` 跟随系统、`zh`、`en`，以后核心给的别的标签）：记成人选的语言。
     * 跟随系统的清掉。已经是了的什么都不做。
     */
    fun apply(context: Context, value: Any?) {
        val tag = LanguageTable.normalize(value?.toString())?.let { LanguageTable.entry(it)?.locale ?: it }
        if (Build.VERSION.SDK_INT >= 33) {
            val lm = context.getSystemService(LocaleManager::class.java) ?: return
            val want = if (tag == null) LocaleList.getEmptyLocaleList() else LocaleList.forLanguageTags(tag)
            // 系统随后发配置变化，应用照新的配置重算（LiteMiyuApp.onConfigurationChanged）；配置到以前以刚选的为准（[chosenHere]）
            if (lm.applicationLocales != want) {
                chosenHere = want.toLanguageTags()
                lm.applicationLocales = want
            }
            return
        }
        val prefs = prefs(context)
        if (prefs.getString(KEY, null) == tag) return
        prefs.edit().putString(KEY, tag).apply()
        refresh()
    }

    /**
     * Android 13 起人刚在应用的设置里选的（写进 `LocaleManager` 的标签，空的是跟随系统）：系统给应用的配置跟上以前以它为准
     * （[LanguageRule.caughtUp]，[LanguageSync] 跟上了就清掉）。没有是 null。
     */
    @Volatile
    var chosenHere: String? = null

    /** Android 12 及以下记下的语言标签（跟随系统是 null）。 */
    fun savedTag(context: Context): String? = prefs(context).getString(KEY, null)

    /**
     * 系统给应用的配置（不是 [resources] 换过的那一份）。Android 13 起人在系统设置里给应用单独选了语言的，里面的语言就是选的那一种，
     * 没选的是系统的语言列表；以下一直是系统的。
     */
    fun systemConfig(context: Context): Configuration {
        val a = context.applicationContext ?: context
        return ((a as? ContextWrapper)?.baseContext ?: a).resources.configuration
    }

    /** 人选的语言的先后：Android 13 起是系统给应用的配置里的；以下是应用记的，没记的是系统的。 */
    private fun preferred(a: Context): List<String> {
        val system = LanguageTable.split(systemConfig(a).locales.toLanguageTags())
        if (Build.VERSION.SDK_INT >= 33) return system
        return LanguageTable.split(savedTag(a)).ifEmpty { system }
    }

    /**
     * 照这一刻的界面语言给的资源（[owner] 是应用、页面、前台服务自己；[base] 是它原来的资源）。只换语言（`Configuration` 里别的项不定，
     * 明暗、字体大小、方向照旧跟着系统变）；同一种语言的复用 [cache] 里那一份。还没 [init] 的照原来的。
     */
    fun resources(owner: ContextWrapper, base: Resources, cache: Array<Pair<Locale, Resources>?>): Resources {
        if (app == null || owner.baseContext == null) return base
        val l = locale
        cache[0]?.let { (made, res) -> if (made == l) return res }
        val override = Configuration().apply {
            // 新建的 Configuration 里只有字体大小不是「不定」（1.0）：清掉，不然会把系统的字体大小盖住
            fontScale = 0f
            setLocales(LocaleList(l))
        }
        val res = owner.baseContext.createConfigurationContext(override).resources
        cache[0] = l to res
        return res
    }

    /**
     * 只在 debug 包里：假装核心声明了这几种语言（逗号隔开，空的取消），看核心还没有的语言（繁体）的资源用。`MainActivity` 从启动的
     * intent 里收（`--es debug_core_languages en,zh-Hans,zh-Hant`）。release 包里 [BuildConfig.DEBUG] 是假，这一段编不进去。
     */
    fun setDebugCore(context: Context, tags: String) {
        if (!BuildConfig.DEBUG) return
        prefs(context).edit().putString(KEY_DEBUG_CORE, tags).apply()
        refresh()
    }

    private fun debugCore(): List<String>? {
        if (!BuildConfig.DEBUG) return null
        val a = app ?: return null
        return LanguageTable.split(prefs(a).getString(KEY_DEBUG_CORE, null)).takeIf { it.isNotEmpty() }
    }

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
