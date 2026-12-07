package io.github.miyu_agent.litemiyu.ui.flash

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import io.github.miyu_agent.litemiyu.BuildConfig

/**
 * 只在 debug 包里：从电脑上发一句提示，验收时在底部面板、对话框、抽屉、键盘开着时也能当场出一句（这些时候真的提示不一定碰得上）。
 * `adb shell am broadcast -a io.github.miyu_agent.litemiyu.DEBUG_FLASH -p <包名> --es text '……' [--ez long true]`。
 * release 包里 [BuildConfig.DEBUG] 是假，这一段编不进去。
 */
@Composable
internal fun FlashDebugHook() {
    if (!BuildConfig.DEBUG) return
    val context = LocalContext.current
    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent) {
                Flash.show(context, intent.getStringExtra("text").orEmpty(), intent.getBooleanExtra("long", false))
            }
        }
        ContextCompat.registerReceiver(context, receiver, IntentFilter(ACTION), ContextCompat.RECEIVER_EXPORTED)
        onDispose { context.unregisterReceiver(receiver) }
    }
}

private const val ACTION = "io.github.miyu_agent.litemiyu.DEBUG_FLASH"
