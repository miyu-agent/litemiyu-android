package io.github.miyu_agent.litemiyu.platform

import android.app.UiModeManager
import android.app.WallpaperColors
import android.app.WallpaperManager
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.annotation.RequiresApi
import io.github.miyu_agent.litemiyu.ui.theme.ColorSource
import io.github.miyu_agent.litemiyu.ui.theme.DarkMode
import io.github.miyu_agent.litemiyu.ui.theme.Look
import io.github.miyu_agent.litemiyu.ui.theme.Schemes
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * 外观的偏好（配色来源、明暗、自选的强调色；docs/02 第七节第 8 条）和壁纸的颜色。偏好存在应用自己的 SharedPreferences 里，
 * 不进核心的配置。
 *
 * 启动时不闪：偏好和上一次读到的壁纸颜色都在 [Application.onCreate] 里同步读出来（一个很小的文件），第一帧就是对的配色；
 * 壁纸的颜色随后在后台重读一次（[start]），换了才变。壁纸换了由系统通知（`addOnColorsChangedListener`，API 27 起，不要权限）。
 *
 * 明暗：Android 12 起同时告诉系统这个应用的明暗（`UiModeManager.setApplicationNightMode`），系统画的启动画面、键盘之外的窗口
 * 也就跟着变，打开应用时不会先亮一下再变暗。
 */
class AppearanceStore(private val context: Context) {
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val _look = MutableStateFlow(load())
    val look: StateFlow<Look> = _look.asStateFlow()

    /** 这台手机读不读得到壁纸的颜色（Android 8.1 起）。读不到的，「跟随壁纸」那一项不能选。 */
    val wallpaperSupported: Boolean get() = Build.VERSION.SDK_INT >= Look.WALLPAPER_MIN_SDK

    /** 有没有系统的动态配色（Android 12 起）：有的，「跟随壁纸」下面多一个「用系统的动态配色」的开关。 */
    val systemColorsSupported: Boolean get() = Build.VERSION.SDK_INT >= Look.DYNAMIC_MIN_SDK

    private fun load(): Look {
        val d = Look.default(Build.VERSION.SDK_INT)
        val source = prefs.getString(KEY_SOURCE, null)?.let { s -> ColorSource.entries.firstOrNull { it.name == s } }
            ?.takeIf { it != ColorSource.WALLPAPER || wallpaperSupported } ?: d.source
        val mode = prefs.getString(KEY_MODE, null)?.let { s -> DarkMode.entries.firstOrNull { it.name == s } } ?: d.mode
        return Look(
            source = source,
            mode = mode,
            accent = prefs.getInt(KEY_ACCENT, d.accent),
            systemColors = prefs.getBoolean(KEY_SYSTEM_COLORS, false),
            wallpaper = if (prefs.contains(KEY_WALLPAPER)) prefs.getInt(KEY_WALLPAPER, 0) else null,
        )
    }

    fun setSource(source: ColorSource) {
        if (source == ColorSource.WALLPAPER && !wallpaperSupported) return
        prefs.edit().putString(KEY_SOURCE, source.name).apply()
        _look.update { it.copy(source = source) }
    }

    fun setMode(mode: DarkMode) {
        prefs.edit().putString(KEY_MODE, mode.name).apply()
        _look.update { it.copy(mode = mode) }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) tellSystem(mode)
    }

    /** 自选的强调色。拖滑条时每一下都换（[persist] 为假，只换内存里的），松手时才写进设置。 */
    fun setAccent(seed: Int, persist: Boolean = true) {
        if (persist) prefs.edit().putInt(KEY_ACCENT, seed).apply()
        _look.update { it.copy(accent = seed) }
    }

    fun setSystemColors(on: Boolean) {
        prefs.edit().putBoolean(KEY_SYSTEM_COLORS, on).apply()
        _look.update { it.copy(systemColors = on) }
    }

    @RequiresApi(Build.VERSION_CODES.S)
    private fun tellSystem(mode: DarkMode) {
        val ui = context.getSystemService(UiModeManager::class.java) ?: return
        ui.setApplicationNightMode(
            when (mode) {
                DarkMode.SYSTEM -> UiModeManager.MODE_NIGHT_AUTO
                DarkMode.LIGHT -> UiModeManager.MODE_NIGHT_NO
                DarkMode.DARK -> UiModeManager.MODE_NIGHT_YES
            },
        )
    }

    /** 在后台重读一次壁纸的颜色，并且跟着壁纸变（应用活着就一直听；系统只在壁纸换了时叫一次）。 */
    fun start(scope: CoroutineScope) {
        if (!wallpaperSupported) return
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O_MR1) return
        val wm = WallpaperManager.getInstance(context) ?: return
        wm.addOnColorsChangedListener({ colors, which ->
            if (which and WallpaperManager.FLAG_SYSTEM != 0) noteWallpaper(seedOf(colors))
        }, Handler(Looper.getMainLooper()))
        scope.launch(Dispatchers.IO) {
            val seed = runCatching { seedOf(wm.getWallpaperColors(WallpaperManager.FLAG_SYSTEM)) }.getOrNull()
            launch(Dispatchers.Main) { noteWallpaper(seed) }
        }
    }

    @RequiresApi(Build.VERSION_CODES.O_MR1)
    private fun seedOf(colors: WallpaperColors?): Int? {
        colors ?: return null
        return Schemes.pickSeed(listOfNotNull(colors.primaryColor, colors.secondaryColor, colors.tertiaryColor).map { it.toArgb() })
    }

    private fun noteWallpaper(seed: Int?) {
        if (seed == _look.value.wallpaper) return
        prefs.edit().apply { if (seed == null) remove(KEY_WALLPAPER) else putInt(KEY_WALLPAPER, seed) }.apply()
        _look.update { it.copy(wallpaper = seed) }
    }

    companion object {
        private const val PREFS = "ui"
        private const val KEY_SOURCE = "look_source"
        private const val KEY_MODE = "look_mode"
        private const val KEY_ACCENT = "look_accent"
        private const val KEY_SYSTEM_COLORS = "look_system_colors"
        private const val KEY_WALLPAPER = "look_wallpaper_seed"
    }
}
