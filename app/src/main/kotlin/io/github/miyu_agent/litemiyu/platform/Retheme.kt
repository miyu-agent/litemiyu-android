package io.github.miyu_agent.litemiyu.platform

import android.app.Activity
import android.graphics.Bitmap
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.PixelCopy
import android.view.View
import android.view.ViewGroup
import android.view.animation.AccelerateDecelerateInterpolator
import android.widget.ImageView
import androidx.annotation.RequiresApi

/**
 * 换颜色（明暗、配色方案、强调色）时整页一起淡过去，照 miyu-web `src/lib/retheme.js`（浏览器的视图过渡：旧的一张画面淡出、新的
 * 淡入，`packages/theme/style.css` 0.3 秒乘动画系数）：先把窗口现在的样子拷一张（`PixelCopy`，从屏幕的那一层拷、不重画），
 * 盖在最上面，再真去换颜色（Compose 照新的颜色重画，页面、滚到哪、输入框里的字、开着的抽屉都不动，只是颜色变了），盖着的那一张
 * 在 [MS] 毫秒里淡掉、拿掉。盖着的那一张不接触摸，点按照常落到下面。
 *
 * 直接换、不过渡的：Android 8 以前（没有按窗口拷的 `PixelCopy`）、系统「移除动画」、窗口还没排好、拷不成的。连着换（上一次还没淡完）
 * 时上一张当场拿掉，从现在的样子再拷一张（同一时刻只有一张，十来兆的图不叠两份）。
 */
class Retheme(private val activity: Activity) {
    private var cover: ImageView? = null

    /** 换颜色：[change] 真去改（写偏好、交新的配色），有过渡的时候在拷好旧画面以后才跑。 */
    fun run(change: () -> Unit) {
        val decor = activity.window?.decorView as? ViewGroup
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || decor == null || !animating() || decor.width <= 0 || decor.height <= 0 ||
            !decor.isAttachedToWindow
        ) {
            change()
            return
        }
        drop()
        copy(decor, change)
    }

    @RequiresApi(Build.VERSION_CODES.O)
    private fun copy(decor: ViewGroup, change: () -> Unit) {
        val shot = try {
            Bitmap.createBitmap(decor.width, decor.height, Bitmap.Config.ARGB_8888)
        } catch (e: OutOfMemoryError) {
            change()
            return
        }
        try {
            PixelCopy.request(activity.window, shot, { result ->
                if (result != PixelCopy.SUCCESS || activity.isFinishing) {
                    shot.recycle()
                    change()
                } else {
                    fade(decor, shot, change)
                }
            }, Handler(Looper.getMainLooper()))
        } catch (e: IllegalArgumentException) {
            // 窗口的画面还没有（刚起来、正在换）
            shot.recycle()
            change()
        }
    }

    private fun fade(decor: ViewGroup, shot: Bitmap, change: () -> Unit) {
        val view = ImageView(activity).apply {
            setImageBitmap(shot)
            scaleType = ImageView.ScaleType.FIT_XY
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        }
        decor.addView(view, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        cover = view
        change()
        // ViewPropertyAnimator 自己乘系统的动画时长系数
        view.animate().alpha(0f).setDuration(MS).setInterpolator(AccelerateDecelerateInterpolator()).withEndAction {
            if (cover === view) drop()
        }.start()
    }

    /** 拿掉盖着的那一张（淡完了、又换了一次、页面没了）。 */
    fun drop() {
        val view = cover ?: return
        cover = null
        view.animate().cancel()
        (view.parent as? ViewGroup)?.removeView(view)
        view.setImageDrawable(null)
    }

    private fun animating(): Boolean =
        Settings.Global.getFloat(activity.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f

    companion object {
        /** 淡过去多久（miyu-web 0.3 秒）。 */
        const val MS = 300L
    }
}
