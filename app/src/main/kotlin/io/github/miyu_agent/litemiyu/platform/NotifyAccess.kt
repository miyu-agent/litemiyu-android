package io.github.miyu_agent.litemiyu.platform

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 发通知的权限（Android 13 起要申请）和「问过没有」。「问过没有」是界面自己的小事，记在应用自己的 SharedPreferences 里
 * （不是核心的配置）。[refresh] 在应用回到前台、权限对话框关掉以后调。
 */
class NotifyAccess(private val context: Context) {
    data class State(val granted: Boolean, val asked: Boolean)

    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(read())
    val state: StateFlow<State> = _state.asStateFlow()

    fun refresh() {
        _state.value = read()
    }

    fun markAsked() {
        prefs.edit().putBoolean(KEY_ASKED, true).apply()
        refresh()
    }

    private fun read() = State(granted(), prefs.getBoolean(KEY_ASKED, false))

    private fun granted(): Boolean =
        Build.VERSION.SDK_INT < NoticeRules.PERMISSION_SINCE ||
            context.checkSelfPermission(PERMISSION) == PackageManager.PERMISSION_GRANTED

    companion object {
        const val PERMISSION = "android.permission.POST_NOTIFICATIONS"
        private const val PREFS = "ui"
        private const val KEY_ASKED = "asked_notifications"
    }
}
