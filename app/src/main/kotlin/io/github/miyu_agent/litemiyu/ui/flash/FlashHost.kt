package io.github.miyu_agent.litemiyu.ui.flash

import android.graphics.PixelFormat
import android.os.Build
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.accessibility.AccessibilityManager
import android.view.animation.PathInterpolator
import androidx.compose.runtime.CompositionContext
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.findViewTreeLifecycleOwner
import androidx.lifecycle.findViewTreeViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.findViewTreeSavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import io.github.miyu_agent.litemiyu.ui.Motion

/** 提示停在哪、多宽（像素，[FlashLayer] 照页面的窗口和让开的边算好交过来）。[z]：影子的高；[drop]：出来时从上面落下来多少。 */
internal data class FlashGeometry(val top: Int, val x: Int, val maxWidth: Int, val z: Float, val drop: Float)

/**
 * 页面那一层的提示（[Flash] 交给它）：每一句一个自己的小窗口，盖在页面、底部面板、对话框上面（docs/02 第四节「提示」）。
 *
 * 为什么是窗口：底部面板（Material 3 的 `ModalBottomSheet`）和对话框（`Dialog`、`AlertDialog`）都是盖在页面上面的另一个窗口，
 * 画在页面里的东西（包括 Compose 的 `Popup`：它是挂在页面窗口下面的子窗口）会被它们盖住。这里加的是和对话框同一种的应用窗口
 * （`TYPE_APPLICATION`，挂在页面的令牌上），同一种窗口后加的在上面，所以出来时盖得住当时开着的面板和对话框。
 * 窗口只有提示那么大（宽、高都照内容），不抢焦点（`FLAG_NOT_FOCUSABLE`：键盘不收、输入框的焦点不动），提示以外的触摸照常落到下面的窗口；
 * 提示自己那一块吃触摸：点一下、往上划就收。不占页面的排版：页面的内容、输入框、跟随器的视口都不知道它在。
 *
 * 新的一句替掉正在显示的（原来的那个窗口当场拿掉），同一句连着来只接着停（[FlashPlan.arrive]）。
 */
internal class FlashHost(private val anchor: View, private val composition: CompositionContext) {
    private val wm: WindowManager? = anchor.context.getSystemService(WindowManager::class.java)
    private var geometry = FlashGeometry(0, 0, Int.MAX_VALUE, 0f, 0f)
    private var motion = true
    private var shown: Shown? = null

    /** 显示着的那一句。[until]：到这一刻（`uptimeMillis`）收；[held]：手指按着，先不收。 */
    private inner class Shown(val text: String, var until: Long, val frame: FlashFrame) {
        var leaving = false
        var held = false
        val timeout = Runnable { leave(this, away = false) }
    }

    fun update(g: FlashGeometry, motion: Boolean) {
        this.motion = motion
        if (g == geometry) return
        geometry = g
        val s = shown ?: return
        s.frame.requestLayout()
        try {
            wm?.updateViewLayout(s.frame, params(g))
        } catch (_: IllegalArgumentException) {
            // 窗口已经不在了
        }
    }

    /** 页面能画（挂在窗口上、在前台）时显示并返回真；不能时返回假，由 [Flash] 退回系统的 Toast。 */
    fun show(text: String, long: Boolean): Boolean {
        if (wm == null || !anchor.isAttachedToWindow) return false
        val state = anchor.findViewTreeLifecycleOwner()?.lifecycle?.currentState ?: return false
        if (!state.isAtLeast(Lifecycle.State.STARTED)) return false
        val now = SystemClock.uptimeMillis()
        val ms = FlashPlan.durationMs(long, ::recommended)
        val cur = shown
        when (FlashPlan.arrive(cur?.text, cur?.leaving == true, text)) {
            FlashPlan.Arrive.EXTEND -> {
                val s = cur ?: return true
                s.until = FlashPlan.extendUntil(s.until, now, ms)
                schedule(s)
            }
            FlashPlan.Arrive.REPLACE -> {
                cur?.let { dropNow(it) }
                shown = open(text, now + ms)
            }
        }
        return true
    }

    /** 页面走了、到后台了：显示着的当场拿掉（回来时不再冒出一条旧的）。 */
    fun close() {
        shown?.let { dropNow(it) }
    }

    private fun recommended(ms: Int): Int {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return ms
        val a11y = anchor.context.getSystemService(AccessibilityManager::class.java) ?: return ms
        return a11y.getRecommendedTimeoutMillis(ms, AccessibilityManager.FLAG_CONTENT_TEXT)
    }

    private fun open(text: String, until: Long): Shown? {
        val wm = wm ?: return null
        val context = anchor.context
        val g = geometry
        lateinit var s: Shown
        val frame = FlashFrame(context, maxWidth = { geometry.maxWidth }, gestures = object : FlashFrame.Gestures {
            override fun down() = hold(s)
            override fun up(kind: FlashPlan.Release) = released(s, kind)
        })
        val compose = ComposeView(context).apply {
            setParentCompositionContext(composition)
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
            setContent { FlashCard(text) }
        }
        frame.addView(compose, ViewGroup.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        // Compose 要在视图树上找到页面的生命周期、存状态的地方（Compose 自己的 Popup 也照这样从挂它的那个视图抄过来）
        frame.setViewTreeLifecycleOwner(anchor.findViewTreeLifecycleOwner())
        frame.setViewTreeViewModelStoreOwner(anchor.findViewTreeViewModelStoreOwner())
        frame.setViewTreeSavedStateRegistryOwner(anchor.findViewTreeSavedStateRegistryOwner())
        // 影子和出来时落下来的那一段画在窗口的边外面：系统照加窗口那一刻根视图的高（z）给画面四周留出边（两倍的 z），
        // 先用够留下 [FlashGeometry.drop] 的高加上去，加好以后再降回影子的高（留的边只增不减）
        frame.elevation = g.drop / 2f + 1f
        if (motion) {
            frame.alpha = 0f
            frame.translationY = -g.drop
        }
        s = Shown(text, until, frame)
        try {
            wm.addView(frame, params(g))
        } catch (_: RuntimeException) {
            // 页面的窗口正好没了（BadTokenException 等）：这一句不显示
            return null
        }
        frame.elevation = g.z
        if (motion) frame.animate().alpha(1f).translationY(0f).setDuration(Motion.SHORT.toLong()).setInterpolator(EASE).start()
        schedule(s)
        return s
    }

    private fun params(g: FlashGeometry) = WindowManager.LayoutParams(
        ViewGroup.LayoutParams.WRAP_CONTENT,
        ViewGroup.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.TYPE_APPLICATION,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
        PixelFormat.TRANSLUCENT,
    ).apply {
        gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
        x = g.x
        y = g.top
        // 位置照页面的窗口自己算好了（让开了状态栏、刘海），不让系统再照状态栏往下挪
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            fitInsetsTypes = 0
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        title = "LiteMiyu flash"
        // 出来、收起是自己做的（[Motion] 那一套），不要系统的窗口动画
        windowAnimations = 0
    }

    private fun schedule(s: Shown) {
        s.frame.removeCallbacks(s.timeout)
        if (s.held || s.leaving) return
        s.frame.postDelayed(s.timeout, (s.until - SystemClock.uptimeMillis()).coerceAtLeast(0))
    }

    private fun hold(s: Shown) {
        if (s.leaving) return
        s.held = true
        s.frame.removeCallbacks(s.timeout)
        s.frame.animate().cancel()
    }

    private fun released(s: Shown, kind: FlashPlan.Release) {
        if (s.leaving) return
        s.held = false
        when (kind) {
            FlashPlan.Release.TAP -> leave(s, away = false)
            FlashPlan.Release.AWAY -> leave(s, away = true)
            FlashPlan.Release.BACK -> {
                if (motion) {
                    s.frame.animate().alpha(1f).translationY(0f).setDuration(Motion.SHORT.toLong()).setInterpolator(EASE).start()
                } else {
                    s.frame.alpha = 1f
                    s.frame.translationY = 0f
                }
                s.until = FlashPlan.extendUntil(s.until, SystemClock.uptimeMillis(), FlashPlan.AFTER_HOLD_MS)
                schedule(s)
            }
        }
    }

    /** 收起：淡出、往上升走（[away]：划走的接着往上走一个提示的高），走完拿掉窗口。 */
    private fun leave(s: Shown, away: Boolean) {
        if (s.leaving) return
        s.leaving = true
        s.frame.removeCallbacks(s.timeout)
        if (!motion) return remove(s)
        val rise = if (away) s.frame.height.toFloat() else geometry.drop
        s.frame.animate().alpha(0f).translationY(minOf(s.frame.translationY, 0f) - rise).setDuration(Motion.SHORT.toLong())
            .setInterpolator(EASE).withEndAction { remove(s) }.start()
    }

    private fun dropNow(s: Shown) {
        s.leaving = true
        s.frame.removeCallbacks(s.timeout)
        s.frame.animate().cancel()
        if (s.frame.isAttachedToWindow) {
            hide(s)
            try {
                wm?.removeViewImmediate(s.frame)
            } catch (_: IllegalArgumentException) {
                // 已经不在了
            }
        }
        if (shown === s) shown = null
    }

    /**
     * 收完了拿掉窗口。先让窗口整个透明、看不见，过两帧再拿掉：直接拿掉时模拟器上录到过一帧整条提示又亮出来（淡出走完以后，拿掉的那一刻
     * 画面上露出窗口以前的一帧），帮手一百二十七逐帧量到。
     */
    private fun remove(s: Shown) {
        if (shown === s) shown = null
        if (!s.frame.isAttachedToWindow) return
        hide(s)
        s.frame.postOnAnimation {
            s.frame.postOnAnimation {
                if (!s.frame.isAttachedToWindow) return@postOnAnimation
                try {
                    wm?.removeView(s.frame)
                } catch (_: IllegalArgumentException) {
                    // 已经不在了
                }
            }
        }
    }

    /** 窗口整个看不见（窗口这一层的透明度，不只是里面画的东西），不再吃触摸。 */
    private fun hide(s: Shown) {
        s.frame.visibility = View.INVISIBLE
        try {
            wm?.updateViewLayout(s.frame, params(geometry).apply {
                alpha = 0f
                flags = flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
            })
        } catch (_: IllegalArgumentException) {
            // 已经不在了
        }
    }

    private companion object {
        /** 同 [Motion.spec] 的 `FastOutSlowInEasing`。 */
        val EASE = PathInterpolator(0.4f, 0f, 0.2f, 1f)
    }
}
