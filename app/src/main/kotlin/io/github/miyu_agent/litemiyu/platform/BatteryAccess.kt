package io.github.miyu_agent.litemiyu.platform

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 电池优化：本应用是不是已经不受电池优化限制（[ignoring]），请求不受限制（系统标准的对话框）。
 * [refresh] 在应用回到前台时调。
 */
class BatteryAccess(private val context: Context) {
    private val _ignoring = MutableStateFlow(check())
    val ignoring: StateFlow<Boolean> = _ignoring.asStateFlow()

    fun refresh() {
        _ignoring.value = check()
    }

    private fun check(): Boolean =
        context.getSystemService(PowerManager::class.java)?.isIgnoringBatteryOptimizations(context.packageName) == true

    /** 请求不受电池优化限制的系统对话框；交回 false 表示这台设备上没有这个对话框。 */
    fun requestIgnore(from: Context, files: FileAccess): Boolean =
        files.start(from, Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + context.packageName)))

    /** 系统的通知设置里本应用那一页（通知被关了、没给权限时从这里打开）。 */
    fun openNotificationSettings(from: Context, files: FileAccess): Boolean =
        files.start(from, Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
}
