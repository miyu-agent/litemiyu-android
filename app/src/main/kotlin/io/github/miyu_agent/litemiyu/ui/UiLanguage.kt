package io.github.miyu_agent.litemiyu.ui

import android.content.res.Configuration
import android.os.LocaleList
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalConfiguration
import io.github.miyu_agent.litemiyu.platform.AppLanguage
import io.github.miyu_agent.litemiyu.platform.LanguageTable

/** 这一刻的界面语言（标签，[AppLanguage.current]）：照语言挑数据（运行状态的词、发行版的名字）的地方读它，不自己看区域设置。 */
val LocalUiLanguage = staticCompositionLocalOf { LanguageTable.ENGLISH }

/**
 * 整个界面照 [AppLanguage] 定下来的语言画（docs/04-多语言.md）：`LocalConfiguration` 里的语言换成它（字从页面的 `getResources` 取，
 * 那一份已经是这种语言的；这里换配置是让读字的地方在语言变了时重画，「刚刚」「昨天」这类照语言写的也跟着），[LocalUiLanguage] 是它的标签。
 * 语言变了只重画，不重建页面。
 */
@Composable
fun UiLanguage(content: @Composable () -> Unit) {
    val tag by AppLanguage.current.collectAsState()
    val base = LocalConfiguration.current
    val locale = AppLanguage.locale
    val config = remember(base, tag, locale) { Configuration(base).apply { setLocales(LocaleList(locale)) } }
    CompositionLocalProvider(LocalConfiguration provides config, LocalUiLanguage provides tag, content = content)
}
