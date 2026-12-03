package io.github.miyu_agent.litemiyu.platform

import android.content.Context
import android.os.Build
import io.github.miyu_agent.litemiyu.BuildConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 「保持后台运行」那一带的小记录（应用自己的 SharedPreferences，不是核心的配置）：被系统冻住过的提示还要不要再出（帮助页里勾
 * 「不再提示」），以及这台手机算哪个品牌（debug 包里可以临时指定，截各家的帮助页；正式包只看 `Build.MANUFACTURER`）。
 */
class HintPrefs(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val _freezeHintOff = MutableStateFlow(prefs.getBoolean(KEY_FREEZE_OFF, false))
    val freezeHintOff: StateFlow<Boolean> = _freezeHintOff.asStateFlow()

    fun setFreezeHintOff(off: Boolean) {
        prefs.edit().putBoolean(KEY_FREEZE_OFF, off).apply()
        _freezeHintOff.value = off
    }

    /** 这台手机的品牌（帮助页把这一家的那一段放在最前面）。 */
    fun vendor(): Vendor {
        if (BuildConfig.DEBUG) {
            prefs.getString(KEY_DEBUG_VENDOR, null)?.let { name -> Vendor.entries.firstOrNull { it.name == name }?.let { return it } }
        }
        return Vendors.of(Build.MANUFACTURER, Build.BRAND)
    }

    /** 只在 debug 包里起作用：临时把品牌当成 [v]（null 是照真的）。 */
    fun debugVendor(v: Vendor?) {
        prefs.edit().apply { if (v == null) remove(KEY_DEBUG_VENDOR) else putString(KEY_DEBUG_VENDOR, v.name) }.apply()
    }

    companion object {
        private const val PREFS = "ui"
        private const val KEY_FREEZE_OFF = "freeze_hint_off"
        private const val KEY_DEBUG_VENDOR = "debug_vendor"
    }
}
