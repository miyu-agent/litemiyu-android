package io.github.miyu_agent.litemiyu.ui.flash

import android.content.Context
import android.graphics.Outline
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewOutlineProvider
import android.widget.FrameLayout

/**
 * 提示那个小窗口的根（[FlashHost]）：
 * - 量宽度时照 [maxWidth]（页面窗口宽减去两边的边），不照系统给只有内容大小的窗口的那个窄的试排宽度（系统先拿一个对话框的宽度
 *   试排，内容放得下就用它；Compose 不报「放不下」，不改的话长的一句会在横屏里也只用约 320dp 宽折两行）。
 * - 影子照圆角的框画在窗口边外面（[FlashCard] 的框是整个窗口），淡入淡出、上下挪都在这一层做，影子跟着。
 * - 手势：按下先不收，点一下收，往上划跟着手指走、淡下去，划够了收走，没划够弹回去（[FlashPlan.release]）。
 */
internal class FlashFrame(context: Context, private val maxWidth: () -> Int, private val gestures: Gestures) : FrameLayout(context) {
    interface Gestures {
        fun down()

        fun up(kind: FlashPlan.Release)
    }

    private val config = ViewConfiguration.get(context)
    private var downY = 0f
    private var tracker: VelocityTracker? = null

    init {
        clipChildren = false
        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                outline.setRoundRect(0, 0, view.width, view.height, FlashLook.RADIUS_DP * view.resources.displayMetrics.density)
            }
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val cap = maxWidth().coerceAtLeast(0)
        super.onMeasure(MeasureSpec.makeMeasureSpec(cap, MeasureSpec.AT_MOST), heightMeasureSpec)
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        val t = tracker ?: VelocityTracker.obtain().also { tracker = it }
        // 窗口自己在动（跟着手指往上走），速度照屏幕上的坐标算
        t.addMovement(ev)
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downY = ev.rawY
                gestures.down()
            }
            MotionEvent.ACTION_MOVE -> {
                val dy = ev.rawY - downY
                translationY = FlashPlan.dragOffset(dy)
                alpha = FlashPlan.dragAlpha(dy, height)
            }
            MotionEvent.ACTION_UP -> {
                t.computeCurrentVelocity(1000)
                val kind = FlashPlan.release(ev.rawY - downY, t.yVelocity, height, config.scaledTouchSlop, config.scaledMinimumFlingVelocity.toFloat())
                done()
                gestures.up(kind)
            }
            MotionEvent.ACTION_CANCEL -> {
                done()
                gestures.up(FlashPlan.Release.BACK)
            }
        }
        // 提示这一块的触摸都是它自己的（里面没有别的能点的东西）
        return true
    }

    private fun done() {
        tracker?.recycle()
        tracker = null
    }
}
