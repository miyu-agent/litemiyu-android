package io.github.miyu_agent.litemiyu

import android.content.Intent
import android.content.res.Resources
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import android.view.ActionMode
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import io.github.miyu_agent.litemiyu.media.Shared
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.toArgb
import io.github.miyu_agent.litemiyu.platform.AppLanguage
import io.github.miyu_agent.litemiyu.platform.Notices
import io.github.miyu_agent.litemiyu.ui.UiLanguage
import io.github.miyu_agent.litemiyu.platform.Retheme
import io.github.miyu_agent.litemiyu.ui.App
import io.github.miyu_agent.litemiyu.ui.theme.ColorSource
import io.github.miyu_agent.litemiyu.ui.ActionModes
import io.github.miyu_agent.litemiyu.ui.SelectionBack
import io.github.miyu_agent.litemiyu.ui.theme.LiteMiyuTheme
import io.github.miyu_agent.litemiyu.ui.flash.FlashLayer
import io.github.miyu_agent.litemiyu.ui.theme.LocalDark

/** 唯一的 Activity：页面都在 Compose 里（[App]）；状态在 [LiteMiyuApp.engine]，Activity 重建不影响。 */
class MainActivity : ComponentActivity() {
    // 界面的字照 AppLanguage 定下来的那一种（docs/04-多语言.md），不让 Android 自己去资源里匹配：系统是繁体、定下来的是英文时，
    // 有了繁体的资源也用英文的。换了语言不重建页面：这里交新的一份，Compose 照 AppLanguage.current 重画（下面 setContent 里）。
    private val localized = arrayOfNulls<Pair<java.util.Locale, Resources>>(1)

    override fun getResources(): Resources = AppLanguage.resources(this, super.getResources(), localized)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as LiteMiyuApp
        val engine = app.engine
        // 只在 debug 包里：临时用「简洁」的那套配色（截图对照时用；外观的偏好不变）。
        val simple = BuildConfig.DEBUG && intent.getBooleanExtra(EXTRA_SIMPLE_PALETTE, false)
        debugLanguages(intent)
        if (savedInstanceState == null) {
            fromNotice(intent)
            fromShare(intent)
        }
        enableEdgeToEdge()
        val appearance = app.platform.appearance
        // 人改颜色时整页淡过去（[Retheme]）：这一页在的时候由它来换
        appearance.transition = transition
        setContent {
            val saved by appearance.look.collectAsState()
            val look = if (simple) saved.copy(source = ColorSource.SIMPLE) else saved
            LiteMiyuTheme(look) {
                // 外观的明暗可以和系统不一样：状态栏、导航栏的图标照应用的明暗；窗口的底色照这一套的底色（键盘收起、页面切换时
                // 露出来的那一点不是别的颜色）。
                val dark = LocalDark.current
                val background = MaterialTheme.colorScheme.background.toArgb()
                SideEffect { followLook(dark, background) }
                UiLanguage {
                    App(engine, app.navigator, app.platform, app.sessionViews)
                    // 一闪而过的提示从顶上出来（docs/02 第四节「提示」）：主题、语言、字体大小跟着页面
                    FlashLayer()
                    // 选了字以后返回键先收选区（SelectionBack.kt）：在 App 之后画，登记的返回处理在页面的后面
                    SelectionBack(actionModes)
                }
            }
        }
    }

    // 选区上方浮着的复制、全选条开着的那一条（选了字以后返回键先收它，SelectionBack.kt）
    private val actionModes = ActionModes()

    override fun onActionModeStarted(mode: ActionMode) {
        super.onActionModeStarted(mode)
        actionModes.started(mode)
    }

    override fun onActionModeFinished(mode: ActionMode) {
        super.onActionModeFinished(mode)
        actionModes.finished(mode)
    }

    private var applied: Pair<Boolean, Int>? = null
    private val retheme = Retheme(this)
    private val transition: (() -> Unit) -> Unit = { retheme.run(it) }

    override fun onDestroy() {
        retheme.drop()
        val appearance = (application as LiteMiyuApp).platform.appearance
        // 新的一页可能已经交了自己的（重建时新的先 onCreate）
        if (appearance.transition === transition) appearance.transition = null
        super.onDestroy()
    }

    private fun followLook(dark: Boolean, background: Int) {
        if (applied == dark to background) return
        applied = dark to background
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(TRANSPARENT, TRANSPARENT) { dark },
            navigationBarStyle = SystemBarStyle.auto(LIGHT_SCRIM, DARK_SCRIM) { dark },
        )
        window.setBackgroundDrawable(ColorDrawable(background))
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        debugLanguages(intent)
        fromNotice(intent)
        fromShare(intent)
    }

    /** 只在 debug 包里：假装核心声明了这几种语言（[AppLanguage.setDebugCore]），看核心还没有的语言的资源用；把现在的版本临时当成别的（检查更新的实测）。 */
    private fun debugLanguages(intent: Intent?) {
        if (!BuildConfig.DEBUG) return
        intent?.getStringExtra(EXTRA_DEBUG_CORE_LANGUAGES)?.let { AppLanguage.setDebugCore(this, it) }
        intent?.getStringExtra(EXTRA_DEBUG_APP_VERSION)?.let { (application as LiteMiyuApp).debugAppVersion(it) }
    }

    /** 别的应用分享来的（[Shared]）：回到对话页，字进输入框，图、文件进附件区；不自动发。 */
    private fun fromShare(intent: Intent?) {
        val shared = Shared.of(intent, contentResolver) ?: return
        (application as LiteMiyuApp).receiveShare(shared)
    }

    /** 从通知进来（[Notices.EXTRA_SESSION]）：回到那个会话的对话页。 */
    private fun fromNotice(intent: Intent?) {
        if (intent?.hasExtra(Notices.EXTRA_SESSION) != true) return
        (application as LiteMiyuApp).openFromNotice(intent.getStringExtra(Notices.EXTRA_SESSION))
    }

    override fun onResume() {
        super.onResume()
        // 从系统的授权页、设置页回来：重查文件权限、发通知的权限。
        val platform = (application as LiteMiyuApp).platform
        platform.files.refresh()
        platform.notify.refresh()
        platform.battery.refresh()
    }

    companion object {
        const val EXTRA_SIMPLE_PALETTE = "lma.simple_palette"

        /** 只在 debug 包里认：假装核心声明了的语言，逗号隔开（`en,zh-Hans,zh-Hant`），空的取消。 */
        const val EXTRA_DEBUG_CORE_LANGUAGES = "debug_core_languages"

        /** 只在 debug 包里认：把现在的版本临时当成这个（`2026.12.0`），空的取消；同时清掉检查更新的记录（[LiteMiyuApp.debugAppVersion]）。 */
        const val EXTRA_DEBUG_APP_VERSION = "debug_app_version"

        // 导航栏的半透明底色：照 enableEdgeToEdge() 默认用的那两个（三键导航时才看得见）。
        private const val TRANSPARENT = 0x00000000
        private const val LIGHT_SCRIM = 0xE6FFFFFF.toInt()
        private const val DARK_SCRIM = 0x801B1B1B.toInt()
    }
}
