package io.github.miyu_agent.litemiyu.platform

import android.app.UiModeManager
import android.app.WallpaperColors
import android.app.WallpaperManager
import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.annotation.RequiresApi
import io.github.miyu_agent.litemiyu.ui.theme.ColorSource
import io.github.miyu_agent.litemiyu.ui.theme.DarkMode
import io.github.miyu_agent.litemiyu.ui.theme.Look
import io.github.miyu_agent.litemiyu.ui.theme.LookPrefs
import io.github.miyu_agent.litemiyu.ui.theme.Looks
import io.github.miyu_agent.litemiyu.ui.theme.Schemes
import io.github.miyu_agent.litemiyu.ui.theme.SimpleAccent
import io.github.miyu_agent.litemiyu.ui.theme.StoredLook
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * 外观的偏好（明暗、配色方案、「简洁」的强调色；docs/02 第十五节）和壁纸的颜色。偏好存在应用自己的 SharedPreferences 里，
 * 不进核心的配置。旧版本存的值（内置配色、自选强调色、动态配色的开关）启动时迁到新的（[LookPrefs]），写回、删掉旧的键。
 *
 * 启动时不闪：偏好和上一次读到的壁纸颜色都在 [Application.onCreate] 里同步读出来（一个很小的文件），第一帧就是对的配色；
 * 壁纸的颜色随后在后台重读一次（[start]），换了才变。壁纸换了由系统通知（`addOnColorsChangedListener`，API 27 起，不要权限）。
 *
 * 明暗：Android 12 起同时告诉系统这个应用的明暗（`UiModeManager.setApplicationNightMode`），系统画的启动画面、键盘之外的窗口
 * 也就跟着变，打开应用时不会先亮一下再变暗。
 *
 * 人改的（外观页、抽屉里换明暗的按钮）经 [transition] 换：页面开着时由它整页淡过去（[Retheme]），没有页面时直接换。
 */
class AppearanceStore(private val context: Context) {
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val _look = MutableStateFlow(load())
    val look: StateFlow<Look> = _look.asStateFlow()

    init {
        // 系统记着的应用明暗（setApplicationNightMode）和偏好对一次：偏好被清掉过（清数据以外的路子）时两边会不一样，
        // 「跟随系统」却一直是深色。一样的时候系统什么都不做。
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) tellSystem(_look.value.mode)
    }

    /** 换颜色的过渡（[Retheme.run]）：页面在的时候由 Activity 交进来，没了交回 null。 */
    var transition: ((() -> Unit) -> Unit)? = null

    private fun change(block: () -> Unit) = transition?.invoke(block) ?: block()

    /** 这台手机读不读得到壁纸的颜色（Android 8.1 起）。 */
    val wallpaperSupported: Boolean get() = Build.VERSION.SDK_INT >= Look.WALLPAPER_MIN_SDK

    private fun load(): Look {
        val stored = StoredLook(
            source = prefs.getString(KEY_SOURCE, null),
            mode = prefs.getString(KEY_MODE, null),
            accent = prefs.getString(KEY_ACCENT, null),
            // 旧版本的自选强调色存的是一个颜色（Int）；类型不对的读不出来，当没存过。
            legacyAccent = runCatching { if (prefs.contains(KEY_LEGACY_ACCENT)) prefs.getInt(KEY_LEGACY_ACCENT, 0) else null }.getOrNull(),
            wallpaper = runCatching { if (prefs.contains(KEY_WALLPAPER)) prefs.getInt(KEY_WALLPAPER, 0) else null }.getOrNull(),
        )
        val look = LookPrefs.read(stored, Build.VERSION.SDK_INT)
        if (LookPrefs.isLegacy(stored) || prefs.contains(KEY_LEGACY_SYSTEM_COLORS)) {
            prefs.edit()
                .putString(KEY_SOURCE, look.source.name)
                .putString(KEY_ACCENT, look.accent.id)
                .remove(KEY_LEGACY_ACCENT)
                .remove(KEY_LEGACY_SYSTEM_COLORS)
                .apply()
        }
        return look
    }

    fun setSource(source: ColorSource) {
        if (source == ColorSource.WALLPAPER && !wallpaperSupported) return
        if (source == _look.value.source) return
        change {
            prefs.edit().putString(KEY_SOURCE, source.name).apply()
            _look.update { it.copy(source = source) }
        }
    }

    fun setMode(mode: DarkMode) {
        if (mode == _look.value.mode) return
        change {
            prefs.edit().putString(KEY_MODE, mode.name).apply()
            _look.update { it.copy(mode = mode) }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) tellSystem(mode)
        }
    }

    /**
     * 抽屉里换明暗的按钮（[Looks.toggled]）：[dark] 是现在显示的明暗。切完和手机一样的回到「跟随系统」。
     */
    fun toggleDark(dark: Boolean) = setMode(Looks.toggled(dark, systemDark()))

    /**
     * 手机这一刻是不是深色。应用自己的配置、`Resources.getSystem()` 都不行：Android 12 起应用的明暗经 setApplicationNightMode 告诉了
     * 系统，这两处读到的都是这个应用的明暗（模拟器上实测，帮手五十七）。12 起读系统的夜间模式设置（`UiModeManager.getNightMode`，
     * 是手机的那一项）；设成「自动」「定时」的这里算不出这一刻，照系统那一份配置。
     */
    private fun systemDark(): Boolean {
        val config = Resources.getSystem().configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return config
        return when (context.getSystemService(UiModeManager::class.java)?.nightMode) {
            UiModeManager.MODE_NIGHT_YES -> true
            UiModeManager.MODE_NIGHT_NO -> false
            else -> config
        }
    }

    /** 「简洁」的强调色。 */
    fun setAccent(accent: SimpleAccent) {
        if (accent == _look.value.accent) return
        change {
            prefs.edit().putString(KEY_ACCENT, accent.id).apply()
            _look.update { it.copy(accent = accent) }
        }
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
        private const val KEY_ACCENT = "look_simple_accent"
        private const val KEY_WALLPAPER = "look_wallpaper_seed"

        // 旧版本的键：读一次、迁完删掉。
        private const val KEY_LEGACY_ACCENT = "look_accent"
        private const val KEY_LEGACY_SYSTEM_COLORS = "look_system_colors"
    }
}
