package io.github.miyu_agent.litemiyu

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import io.github.miyu_agent.litemiyu.media.Shared
import io.github.miyu_agent.litemiyu.platform.Notices
import io.github.miyu_agent.litemiyu.ui.App
import io.github.miyu_agent.litemiyu.ui.theme.LiteMiyuTheme

/** 唯一的 Activity：页面都在 Compose 里（[App]）；状态在 [LiteMiyuApp.engine]，Activity 重建不影响。 */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as LiteMiyuApp
        val engine = app.engine
        // 只在 debug 包里：Android 12 以上也能看内置的那套配色（截图对照终端界面时用）。
        val builtin = BuildConfig.DEBUG && intent.getBooleanExtra(EXTRA_BUILTIN_PALETTE, false)
        if (savedInstanceState == null) {
            fromNotice(intent)
            fromShare(intent)
        }
        enableEdgeToEdge()
        setContent {
            LiteMiyuTheme(dynamic = !builtin) {
                App(engine, app.navigator, app.platform)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        fromNotice(intent)
        fromShare(intent)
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
        const val EXTRA_BUILTIN_PALETTE = "lma.builtin_palette"
    }
}
