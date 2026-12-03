package io.github.miyu_agent.litemiyu.platform

import android.app.Activity
import android.app.LocaleManager
import android.content.Context
import android.content.ContextWrapper
import android.content.res.Configuration
import android.os.Build
import android.os.LocaleList
import java.util.Locale

/**
 * 设置里的「界面语言」（核心的 `ui.language`：`auto` 跟随系统、`zh`、`en`）同时管应用自己的字（功能对照第 20 项：原来只改了核心说的话，
 * 应用的字跟着系统，半中半英）。人在设置里改：应用照核心的这一项换；人在系统设置里另选了应用语言：启动、回到前台时照应用的语言
 * 写回核心（[LanguageSync]）。两边最后一样。
 *
 * Android 13 以上用系统的应用语言接口（`LocaleManager`，和系统设置里的「应用语言」是同一个东西，系统自己重建界面）；以下记在应用自己的
 * 偏好里，Activity 起来时照它换（[wrap]），改了以后重建 Activity。
 */
object AppLanguage {
    private const val PREFS = "app_language"
    private const val KEY = "tag"

    /** 核心的值换成语言标签：跟随系统是 null。 */
    fun tagOf(value: Any?): String? = when (value) {
        "zh" -> "zh-CN"
        "en" -> "en"
        else -> null
    }

    /** 照核心的 `ui.language`（[value]）换应用的语言；已经是了的什么都不做。 */
    fun apply(context: Context, value: Any?) {
        val tag = tagOf(value)
        if (Build.VERSION.SDK_INT >= 33) {
            val lm = context.getSystemService(LocaleManager::class.java) ?: return
            val want = if (tag == null) LocaleList.getEmptyLocaleList() else LocaleList.forLanguageTags(tag)
            if (lm.applicationLocales != want) lm.applicationLocales = want
            return
        }
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (prefs.getString(KEY, null) == tag) return
        prefs.edit().putString(KEY, tag).apply()
        context.activity()?.recreate()
    }

    /** Android 12 及以下记下的语言标签（跟随系统是 null）。 */
    fun savedTag(context: Context): String? = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null)

    /** Android 12 及以下：Activity 的 attachBaseContext 里照记下的语言换（跟随系统的不换）。 */
    fun wrap(base: Context): Context {
        if (Build.VERSION.SDK_INT >= 33) return base
        val tag = base.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null) ?: return base
        val locale = Locale.forLanguageTag(tag)
        // 起核心时给的 LANG 照默认的区域设置（engine/CoreLocale），一起换
        Locale.setDefault(locale)
        val config = Configuration(base.resources.configuration)
        config.setLocale(locale)
        return base.createConfigurationContext(config)
    }

    private tailrec fun Context.activity(): Activity? = when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext.activity()
        else -> null
    }
}
