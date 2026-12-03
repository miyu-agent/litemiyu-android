package io.github.miyu_agent.litemiyu

import android.app.Activity
import android.app.WallpaperManager
import android.graphics.BitmapFactory
import android.os.Bundle
import android.util.Log
import io.github.miyu_agent.litemiyu.ui.theme.ColorSource
import io.github.miyu_agent.litemiyu.ui.theme.DarkMode
import io.github.miyu_agent.litemiyu.ui.theme.SimpleAccent
import java.io.File
import kotlin.concurrent.thread

/**
 * 只在 debug 包里：截外观的图时从 adb 换壁纸、换外观的偏好（模拟器的镜像没有换壁纸的界面）。
 * - `--es wallpaper <文件名>`：应用私有目录 files/ 下的一张图（用 run-as 放进去）设成桌面和锁屏的壁纸。
 * - `--ez clear_wallpaper true`：壁纸换回系统默认的（截完图复原用）。
 * - `--es source WALLPAPER|SIMPLE`、`--es mode SYSTEM|LIGHT|DARK`、`--es accent blue|purple|teal|rose|orange`：和外观页上点一样。
 * 做完关掉自己。日志里记一行（标签 LiteMiyu）。
 */
class DebugLookActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val store = (application as LiteMiyuApp).platform.appearance
        intent.getStringExtra("source")?.let { s -> ColorSource.entries.firstOrNull { it.name == s }?.let(store::setSource) }
        intent.getStringExtra("mode")?.let { s -> DarkMode.entries.firstOrNull { it.name == s }?.let(store::setMode) }
        SimpleAccent.of(intent.getStringExtra("accent"))?.let(store::setAccent)
        val clear = intent.getBooleanExtra("clear_wallpaper", false)
        val name = intent.getStringExtra("wallpaper")
        if (clear) {
            thread {
                val ok = runCatching { WallpaperManager.getInstance(this).clear(WallpaperManager.FLAG_SYSTEM or WallpaperManager.FLAG_LOCK) }
                Log.i(LiteMiyuApp.TAG, "debug wallpaper cleared: ${ok.exceptionOrNull() ?: "ok"}")
                runOnUiThread { finish() }
            }
            return
        }
        if (name == null) {
            finish()
            return
        }
        val file = File(filesDir, name)
        thread {
            val ok = runCatching {
                val bmp = BitmapFactory.decodeFile(file.path) ?: error("读不了 $file")
                WallpaperManager.getInstance(this).setBitmap(bmp, null, true, WallpaperManager.FLAG_SYSTEM or WallpaperManager.FLAG_LOCK)
            }
            Log.i(LiteMiyuApp.TAG, "debug wallpaper $name: ${ok.exceptionOrNull() ?: "ok"}")
            runOnUiThread { finish() }
        }
    }
}
